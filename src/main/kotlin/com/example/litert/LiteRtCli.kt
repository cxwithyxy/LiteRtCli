package com.example.litert

import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.LiteRtLmJniException
import com.google.ai.edge.litertlm.LogSeverity
import com.google.ai.edge.litertlm.SamplerConfig
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.runBlocking
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URI
import java.net.URL
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import kotlin.io.path.Path
import kotlin.io.path.absolutePathString
import kotlin.io.path.createDirectories
import kotlin.io.path.createTempFile
import kotlin.io.path.exists
import kotlin.system.exitProcess

private val detectedProxy: Proxy? = detectProxy()
private const val DOWNLOAD_BUFFER_SIZE = 1024 * 512

fun main(args: Array<String>) = runBlocking {
    if (args.isEmpty()) {
        printTopLevelUsage()
        return@runBlocking
    }

    when (args[0]) {
        "download" -> handleDownload(args.drop(1))
        "run" -> runInference(args.drop(1))
        else -> runInference(args.toList())
    }
}

private fun handleDownload(rawArgs: List<String>) {
    val options = try {
        DownloadOptions.parse(rawArgs)
    } catch (e: IllegalArgumentException) {
        System.err.println("${e.message}\n")
        DownloadOptions.printUsage()
        exitProcess(1)
    }

    options.outputDir.createDirectories()
    options.files.forEach { fileName ->
        val url = buildHfUrl(options.repo, fileName)
        val target = options.outputDir.resolve(fileName.substringAfterLast('/'))
        if (target.exists() && !options.overwrite) {
            println("Skip existing ${target.absolutePathString()} (use --overwrite to re-download)")
        } else {
            try {
                downloadFile(URL(url), target, options.token)
            } catch (e: Exception) {
                System.err.println("Failed to download $fileName: ${e.message}")
                exitProcess(2)
            }
        }
    }
}

private fun runInference(rawArgs: List<String>) = runBlocking {
    val options = try {
        RunOptions.parse(rawArgs.toTypedArray())
    } catch (e: IllegalArgumentException) {
        System.err.println("${e.message}\n")
        RunOptions.printUsage()
        exitProcess(1)
    }

    val modelPath = Path(options.modelPath)
    if (!Files.exists(modelPath)) {
        System.err.println("Model file not found: ${modelPath.absolutePathString()}")
        exitProcess(2)
    }

    warnIfPotentiallyUnsupported(modelPath)
    Engine.setNativeMinLogSeverity(LogSeverity.ERROR)

    val engineConfig = EngineConfig(
        modelPath = modelPath.absolutePathString(),
        backend = Backend.CPU(),
        cacheDir = options.cacheDir?.let { Path(it).toFile().absolutePath }
    )

    println("Initializing LiteRT-LM engine with ${modelPath.absolutePathString()} ...")
    Engine(engineConfig).use { engine ->
        val initStart = System.currentTimeMillis()
        try {
            engine.initialize()
        } catch (e: LiteRtLmJniException) {
            System.err.println("Engine initialization failed: ${e.message}\n")
            if (isPotentiallyIncompatible(modelPath)) {
                System.err.println("Hint: This model may require a newer litertlm-jvm build. Try upgrading the SDK or running it with the official 'lit' CLI to verify.")
            }
            exitProcess(3)
        }
        val initDurationSec = (System.currentTimeMillis() - initStart) / 1000.0
        println("Engine ready in %.2fs".format(initDurationSec))

        val sampler = SamplerConfig(
            topK = options.topK,
            topP = options.topP,
            temperature = options.temperature,
            seed = options.seed
        )
        val conversationConfig = ConversationConfig(
            systemInstruction = options.systemInstruction?.let { Contents.of(it) },
            samplerConfig = sampler
        )

        engine.createConversation(conversationConfig).use { conversation ->
            println("\n>>> ${options.prompt}")
            val genStart = System.currentTimeMillis()
            conversation.sendMessageAsync(options.prompt).collect { message ->
                val chunk = message.toString()
                if (chunk.isNotBlank()) {
                    print(chunk)
                    System.out.flush()
                }
            }
            val genDurationSec = (System.currentTimeMillis() - genStart) / 1000.0
            println("\n---\nGeneration finished in %.2fs".format(genDurationSec))
        }
    }
}

private fun warnIfPotentiallyUnsupported(modelPath: Path) {
    if (isPotentiallyIncompatible(modelPath)) {
        println("⚠️  Warning: ${modelPath.fileName} may require a newer LiteRT-LM runtime (missing LlmModelType metadata). If initialization fails, consider upgrading litertlm-jvm or using the official 'lit' binary.")
    }
}

private fun isPotentiallyIncompatible(modelPath: Path): Boolean {
    val name = modelPath.fileName.toString().lowercase()
    return listOf("deepseek", "r1-distill").any { name.contains(it) }
}

private fun buildHfUrl(repo: String, fileName: String): String {
    val normalizedRepo = repo.trim().trim('/')
    val normalizedFile = fileName.trim().trim('/')
    return "https://huggingface.co/$normalizedRepo/resolve/main/$normalizedFile?download=1"
}

private fun downloadFile(url: URL, target: Path, token: String?) {
    target.parent?.createDirectories()
    val proxy = detectedProxy
    val connection = (if (proxy != null) url.openConnection(proxy) else url.openConnection()) as HttpURLConnection
    connection.connectTimeout = 60_000
    connection.readTimeout = 120_000
    connection.instanceFollowRedirects = true
    if (!token.isNullOrBlank()) {
        connection.setRequestProperty("Authorization", "Bearer $token")
    }

    val responseCode = connection.responseCode
    if (responseCode !in 200..299) {
        val errorStream = connection.errorStream?.bufferedReader()?.readText()
        connection.disconnect()
        throw IllegalStateException("HTTP $responseCode ${connection.responseMessage}${if (!errorStream.isNullOrBlank()) ": $errorStream" else ""}")
    }

    val totalBytes = connection.contentLengthLong
    val humanTarget = target.absolutePathString()
    println("Downloading ${url.path.substringAfterLast('/')} -> $humanTarget")
    val tempFile = createTempFile(target.parent ?: Path("."), target.fileName.toString(), ".part")

    var downloaded = 0L
    var lastLoggedPercent = -1
    val buffer = ByteArray(DOWNLOAD_BUFFER_SIZE)
    val startTime = System.currentTimeMillis()

    BufferedInputStream(connection.inputStream).use { input ->
        BufferedOutputStream(Files.newOutputStream(tempFile)).use { output ->
            while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                output.write(buffer, 0, read)
                downloaded += read
                if (totalBytes > 0) {
                    val percent = ((downloaded * 100) / totalBytes).toInt()
                    if (percent >= lastLoggedPercent + 5) {
                        print("\r${percent.coerceAtMost(100)}% (${humanReadableBytes(downloaded)} / ${humanReadableBytes(totalBytes)})")
                        lastLoggedPercent = percent
                    }
                } else {
                    val elapsed = (System.currentTimeMillis() - startTime) / 1000
                    if (elapsed % 5L == 0L) {
                        print("\rDownloaded ${humanReadableBytes(downloaded)}...")
                    }
                }
            }
        }
    }
    connection.disconnect()
    Files.move(tempFile, target, StandardCopyOption.REPLACE_EXISTING)
    val durationSec = (System.currentTimeMillis() - startTime) / 1000.0
    println("\rDownload complete (${humanReadableBytes(downloaded)} in %.2fs)".format(durationSec))
}

private fun detectProxy(): Proxy? {
    val proxyEnv = System.getenv("ALL_PROXY") ?: System.getenv("HTTPS_PROXY") ?: System.getenv("HTTP_PROXY") ?: return null
    return try {
        val uri = if (proxyEnv.contains("://")) URI(proxyEnv) else URI("http://$proxyEnv")
        val host = uri.host ?: return null
        val port = if (uri.port > 0) uri.port else when {
            uri.scheme.equals("http", true) || uri.scheme.equals("https", true) -> 80
            uri.scheme.startsWith("socks") -> 1080
            else -> 80
        }
        val type = if (uri.scheme.startsWith("socks")) Proxy.Type.SOCKS else Proxy.Type.HTTP
        Proxy(type, InetSocketAddress(host, port))
    } catch (_: Exception) {
        null
    }
}

private fun humanReadableBytes(bytes: Long): String {
    if (bytes <= 0) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var unitIndex = 0
    while (value >= 1024 && unitIndex < units.lastIndex) {
        value /= 1024
        unitIndex++
    }
    return "%.2f %s".format(value, units[unitIndex])
}

private fun printTopLevelUsage() {
    println(
        """
        LiteRT-LM JVM CLI

        Commands:
          download   Download model assets from Hugging Face.
          run        Run inference with a .litertlm model (default command).

        Examples:
          ./gradlew run --args="download --repo litert-community/Qwen2.5-1.5B-Instruct --file README.md"
          ./gradlew run --args="run --model models/Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv4096.litertlm"
          ./gradlew run --args="--model models/Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv4096.litertlm --prompt '你好'"
        """.trimIndent()
    )
}

private data class DownloadOptions(
    val repo: String,
    val files: List<String>,
    val outputDir: Path,
    val token: String?,
    val overwrite: Boolean,
) {
    companion object {
        fun parse(args: List<String>): DownloadOptions {
            var repo: String? = null
            val files = mutableListOf<String>()
            var outputDir = Path("models")
            var token: String? = System.getenv("HUGGING_FACE_HUB_TOKEN") ?: System.getenv("HF_TOKEN")
            var overwrite = false

            var i = 0
            while (i < args.size) {
                when (val arg = args[i]) {
                    "--repo" -> repo = args.getOrNull(++i)
                    "--file" -> files += args.getOrNull(++i)
                        ?: throw IllegalArgumentException("--file requires a value")
                    "--output", "--dir" -> outputDir = Path(args.getOrNull(++i)
                        ?: throw IllegalArgumentException("--output requires a path"))
                    "--token" -> token = args.getOrNull(++i)
                    "--overwrite" -> overwrite = true
                    "--help", "-h" -> {
                        printUsage()
                        exitProcess(0)
                    }
                    else -> throw IllegalArgumentException("Unknown argument for download: $arg")
                }
                i++
            }

            if (repo.isNullOrBlank()) throw IllegalArgumentException("--repo is required")
            if (files.isEmpty()) throw IllegalArgumentException("At least one --file is required")

            return DownloadOptions(
                repo = repo!!,
                files = files,
                outputDir = outputDir,
                token = token,
                overwrite = overwrite
            )
        }

        fun printUsage() {
            println(
                """
                Download command usage:
                  download --repo <huggingface_repo> --file <filename> [--file <filename2> ...]
                           [--output DIR] [--token TOKEN] [--overwrite]

                Examples:
                  download --repo litert-community/Qwen2.5-1.5B-Instruct \
                           --file Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv4096.litertlm \
                           --file tokenizer.model --output models
                """.trimIndent()
            )
        }
    }
}

private data class RunOptions(
    val modelPath: String,
    val prompt: String,
    val systemInstruction: String?,
    val cacheDir: String?,
    val topK: Int,
    val topP: Double,
    val temperature: Double,
    val seed: Int,
) {
    companion object {
        fun parse(args: Array<String>): RunOptions {
            var modelPath: String? = null
            var prompt: String? = null
            var systemInstruction: String? = null
            var cacheDir: String? = null
            var topK = 32
            var topP = 0.9
            var temperature = 1.0
            var seed = 0

            var i = 0
            while (i < args.size) {
                when (val arg = args[i]) {
                    "--model" -> modelPath = args.getOrNull(++i)
                    "--prompt" -> prompt = args.getOrNull(++i)
                    "--system" -> systemInstruction = args.getOrNull(++i)
                    "--cacheDir" -> cacheDir = args.getOrNull(++i)
                    "--topK" -> topK = args.getOrNull(++i)?.toIntOrNull()
                        ?: throw IllegalArgumentException("--topK requires an integer value")
                    "--topP" -> topP = args.getOrNull(++i)?.toDoubleOrNull()
                        ?: throw IllegalArgumentException("--topP requires a double value")
                    "--temperature" -> temperature = args.getOrNull(++i)?.toDoubleOrNull()
                        ?: throw IllegalArgumentException("--temperature requires a double value")
                    "--seed" -> seed = args.getOrNull(++i)?.toIntOrNull()
                        ?: throw IllegalArgumentException("--seed requires an integer value")
                    "--help", "-h" -> {
                        printUsage()
                        exitProcess(0)
                    }
                    else -> {
                        if (prompt == null) {
                            prompt = arg
                        } else {
                            throw IllegalArgumentException("Unknown argument: $arg")
                        }
                    }
                }
                i++
            }

            if (modelPath.isNullOrBlank()) throw IllegalArgumentException("--model is required")
            if (prompt.isNullOrBlank()) {
                prompt = "你好，简单介绍一下你自己。"
            }

            return RunOptions(
                modelPath = modelPath,
                prompt = prompt!!,
                systemInstruction = systemInstruction,
                cacheDir = cacheDir,
                topK = topK,
                topP = topP,
                temperature = temperature,
                seed = seed
            )
        }

        fun printUsage() {
            println(
                """
                Run command usage:
                  run --model <path> [--prompt text] [--system text]
                      [--cacheDir dir] [--topK N] [--topP value] [--temperature value] [--seed N]

                Examples:
                  run --model models/Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv4096.litertlm \
                      --prompt '你好，用两句话介绍你自己。'
                """.trimIndent()
            )
        }
    }
}
