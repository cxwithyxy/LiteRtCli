# LiteRT 模型用 java 运行 / project_memory

## 概述
- 目标：在 Java 环境下运行 LiteRT 模型，最终打包成可通过命令行调用的 JAR。
- 运行环境限定为 PC/JVM（不依赖 Android/Play Services），但先参考官方 LiteRT Java API 文档以了解 API 形态。

## 官方参考（2025-09-29 更新，Play services Java 文档）
> 注：虽然最终目标是 PC/JVM，但该文档帮助我们理解最新 LiteRT Java API 的形态、依赖及 GPU delegate 用法。原文 HTML 已备份至 `docs/litert-java-playservices.html`。
1. **Gradle 依赖（Play Services 版本）**
   ```gradle
   dependencies {
       implementation 'com.google.android.gms:play-services-tflite-java:16.1.0'
       // 可选：LiteRT Support Library
       implementation 'com.google.android.gms:play-services-tflite-support:16.1.0'
       // GPU delegate（目前暂不考虑，可留作后续参考）
       // implementation 'com.google.android.gms:play-services-tflite-gpu:16.2.0'
   }
   ```
2. **初始化 LiteRT**（返回 `Task<Void>`，需监听）
   ```java
   Task<Void> initializeTask = TfLite.initialize(context);
   ```
   - 先以 CPU 方案为主，GPU delegate 说明仅作归档，暂不启用。
3. **创建 Interpreter 并指定运行时**
   ```java
   InterpreterApi.Options opts = new InterpreterApi.Options()
       .setRuntime(TfLiteRuntime.FROM_SYSTEM_ONLY);
   interpreter = InterpreterApi.create(modelBuffer, opts);
   ```
   - `modelBuffer` 为 `.tflite` 模型的 `MappedByteBuffer`。
   - 推荐在 `initializeTask.addOnSuccessListener` 后创建。
4. **执行推理**
   ```java
   interpreter.run(inputBuffer, outputBuffer);
   ```
5. **GPU delegate 与兼容性**
   - 先用 `TfLiteGpu.isGpuDelegateAvailable(context)` 识别可用设备，必要时回退 CPU。
   - GPU delegate 通过 `InterpreterApi.Options().addDelegateFactory(new GpuDelegateFactory())` 注入。
6. **迁移提醒**
   - 迁移后移除旧的 `org.tensorflow:tensorflow-lite:*` 依赖，替换为 Play services 包。
   - 所有 `new Interpreter(...)` 改用 `InterpreterApi.create(...).setRuntime(...)`。
   - TF Lite 2.9+ 才能与 Play services API 共存；2.8 及更早版本不兼容。

## 基础工程骨架（2026-03-14）
- `settings.gradle` 定义 `rootProject.name = "litert-java-cli"`。
- `build.gradle`：
  - 使用 `application` 插件与 Java 17 toolchain。
  - 预置 `org.tensorflow:tensorflow-lite:2.15.0` 与 `tensorflow-lite-support:0.4.4` 依赖（CPU-only 方案）。
  - 设定 `mainClass = 'com.example.litert.Main'`，并添加 JUnit 5 依赖（后续可写单元测试）。
- `src/main/java/com/example/litert/Main.java`：
  - 占位 CLI，可解析 `--model` 参数并输出提示，后续接入 Interpreter。
  - 计划中的 CLI 选项：`--model`、`--input`、`--output`、`--threads` 等。
- 项目根目录下新增 `docs/litert-java-playservices.html`（官方文档离线版）与 `todo.md`（分解任务）。

## 资产 / 模型
- `models/DeepSeek-R1-Distill-Qwen-1.5B_multi-prefill-seq_q8_ekv4096.litertlm`（1.8 GB，2026-03-14 下载），来源：`https://huggingface.co/litert-community/DeepSeek-R1-Distill-Qwen-1.5B`。
  - LiteRT-LM 量化变体，KV cache=4096，适合 CPU 推理测试。
  - 下载命令：`ALL_PROXY=socks5h://172.27.34.8:1080 curl -L -C - -o models/... https://huggingface.co/.../resolve/main/...`。
  - 同目录保留 Hugging Face 提供的 `tokenizer.model`，用于后续 tokenizer 推断。
- `models/Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv4096.litertlm`（1.5 GB，2026-03-14 下载），来源：`https://huggingface.co/litert-community/Qwen2.5-1.5B-Instruct`。
  - LiteRT-LM 官方支持的 Qwen2.5 量化模型，随附 tokenizer。
  - 首次加载耗时 ~9.7s，推理 prompt `你好，用两句话介绍你自己。` 得到稳定输出。

## 模型验证状态
- ✅ **Qwen2.5-1.5B `.litertlm`**：`./gradlew run`（Kotlin CLI + `litertlm-jvm:0.9.0-beta`）可在 JVM/CPU 环境完成初始化与推理。
- ⚠️ **DeepSeek `.litertlm`**：当前 `litertlm-jvm:0.9.0-beta` 初始化阶段报错 `LlmModelType is not set`，原因是旧模型缺少元数据，需改用最新版 `litertlm-jvm`（或自行 Bazel 构建）才会自动推断模型类型。

## CLI 进展
- 新增 `download` 子命令：`download --repo <HF repo> --file <filename> [--output dir] [--token ...] [--overwrite]`，内部使用 `HttpURLConnection`（支持 `ALL_PROXY` / `HTTPS_PROXY` 等环境变量）。
- `run` 命令沿用旧参数，支持 `run` 显式前缀或直接省略。对于文件名包含 `DeepSeek`/`R1-Distill` 的模型会提前输出兼容性 Warning，并在初始化失败时提示升级 SDK。
- 构建 `jar` 任务现在产出 `build/libs/litert-java-cli.jar`（~120 MB），可在安装 JRE 的环境下直接 `java -jar` 使用（fat jar 内置依赖和主类声明）。

## TODO
- [x] 调研 LiteRT Java API（Play Services 文档）并备份资料。
- [x] 获取示例模型资产（DeepSeek-R1-Distill-Qwen-1.5B .litertlm / Qwen2.5-1.5B .litertlm）。
- [x] 评估/验证 stand-alone LiteRT（Qwen2.5-1.5B 在 JVM/CPU 环境推理成功；DeepSeek 待解决）。
- [ ] 构建或接入最新 `litertlm-jvm`（Bazel 输出）以支持 DeepSeek `.litertlm` 的 `LlmModelType` 推断。
- [ ] 准备模型（包含 metadata）并编写输入/输出缓冲转换工具。
- [ ] 设计 CLI/JAR 外壳：加载模型 -> 初始化 -> 推理 -> 输出结果。

