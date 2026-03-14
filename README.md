# LiteRT Java CLI

This project provides a JVM-friendly command-line tool for downloading and running LiteRT-LM `.litertlm` models on desktop (Linux/macOS/Windows with a JRE/JDK 17+). It wraps the LiteRT-LM Kotlin API and exposes two primary commands:

- `download`: fetch `.litertlm`, tokenizer, or other Hugging Face assets.
- `run`: load the model, send a prompt, and stream the generated response.

## Prerequisites

- JDK 17 or higher (Temurin, OpenJDK, etc.).
- Optional: configure `ALL_PROXY`, `HTTPS_PROXY`, or `HTTP_PROXY` if downloads should go through a proxy (socks5 or http supported).
- Optional: set `HUGGING_FACE_HUB_TOKEN` (or `HF_TOKEN`) when downloading gated/private models.

## Quick Start

### 1. Build the CLI

```bash
cd /path/to/LiteRT-java
./gradlew shadowJar
```

This generates `build/libs/litert-cli-all.jar`, a fat jar containing all dependencies.

### 2. Download model assets

Use the `download` command to fetch `.litertlm`, `tokenizer.model`, or README files from a Hugging Face repo. Example:

```bash
java -jar build/libs/litert-cli-all.jar download \
  --repo litert-community/Qwen2.5-1.5B-Instruct \
  --file Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv4096.litertlm \
  --file tokenizer.model \
  --output models
```

The CLI automatically:
- Detects proxy settings via `ALL_PROXY/HTTPS_PROXY/HTTP_PROXY`.
- Prints download progress.
- Respects `--overwrite` (default: skip existing files).
- Uses `HUGGING_FACE_HUB_TOKEN` unless `--token` is specified.

### 3. Run inference

```bash
java -jar build/libs/litert-cli-all.jar run \
  --model models/Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv4096.litertlm \
  --prompt "你好，用两句话介绍你自己。" \
  --topK 16 --topP 0.8 --temperature 0.7
```

Output example:

```
Initializing LiteRT-LM engine with ...
Engine ready in 9.69s

>>> 你好，用两句话介绍你自己。
你好，我是 Qwen，由阿里云开发的超大规模语言模型，能够理解、生成和回答各种问题和任务。
---
Generation finished in 7.86s
```

### 4. Command reference

#### `download`
```
download --repo <hf_repo> --file <filename> [--file <filename2> ...]
         [--output DIR] [--token TOKEN] [--overwrite]
```
Examples:
- Download a `.litertlm` and tokenizer: `download --repo litert-community/Qwen2.5-1.5B-Instruct --file Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv4096.litertlm --file tokenizer.model --output models`
- Re-download with overwrite: add `--overwrite`
- Explicit token: `--token hf_xxx`

#### `run`
```
run --model <path> [--prompt text] [--system text]
    [--cacheDir dir] [--topK N] [--topP value] [--temperature value] [--seed N]
```
Options:
- `--model` (required): path to `.litertlm`
- `--prompt`: text prompt (default: 简单自我介绍)
- `--system`: optional system instruction
- `--topK`, `--topP`, `--temperature`, `--seed`: sampler parameters
- `--cacheDir`: optional cache directory for faster reloads

### 5. Compatibility notes

- **Qwen2.5-1.5B `.litertlm`** verified: loads and runs on JVM/CPU with current `litertlm-jvm:0.9.0-beta`.
- **DeepSeek `.litertlm`**: some legacy models lack `LlmModelType` metadata, causing `LlmModelType is not set`. If this occurs, either:
  - Build the latest LiteRT-LM Kotlin SDK from source (Bazel) where model-type inference is available, or
  - Use the official `lit` CLI binary (from LiteRT-LM releases) for validation.
- CLI warns when a model filename hints at potential compatibility issues.

### 6. Running in development

You can run the CLI without fat jar for quick testing:
```bash
./gradlew run --args="run --model models/Qwen2.5-1.5B...litertlm --prompt '你好'"
```

### 7. Packaging / Distribution

- Main artifact: `build/libs/litert-cli-all.jar`
- Requires JRE/JDK 17+
- Distribute jar + README + sample commands for end users.

## TODO / Future Work

- Integrate Hugging Face download API (resume, checksum).
- Add `list` command to inspect downloaded models.
- Bundle latest `litertlm-jvm` (Bazel build) to support DeepSeek `.litertlm` without warnings.
- Optional: Windows/macOS shell wrappers for convenience.

---

For more details, see `project_memory.md` and `todo.md`. Contributions welcome!
