# LiteRT Java CLI / TODO

1. **调研 stand-alone LiteRT Java 支持**
   - 收集 `org.tensorflow:tensorflow-lite` / `lite-support` 在 PC/JVM 环境的依赖、示例、常见问题。
   - 输出文档（依赖坐标、示例代码片段、native 库加载方式）。
2. **搭建基础工程骨架**
   - 初始化 Gradle/Maven 工程，验证依赖可用。
   - 规划 CLI 参数（模型/输入/输出）。
3. **模型与数据准备**
   - [x] 选择示例 LiteRT 模型：`DeepSeek-R1-Distill-Qwen-1.5B`（litert-community）。
   - [x] 下载 `.litertlm` 量化版本：`models/DeepSeek-R1-Distill-Qwen-1.5B_multi-prefill-seq_q8_ekv4096.litertlm`。
   - [ ] 准备输入输出样本。
4. **实现加载 + 推理流程**
   - 使用 `Interpreter` 完成模型加载、输入输出、推理。
   - 加入日志/错误处理并验证结果。
5. **封装 CLI 并打包 JAR**
   - 解析命令行参数，调用推理流程。
   - 使用 shadowJar 等方式打包带依赖的可执行 JAR。
6. **扩展与优化（可选）**
   - GPU delegate / 多模型支持 / README 等。
