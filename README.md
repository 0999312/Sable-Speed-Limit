# Sable: Speed Limit

Minecraft 1.21.1 · NeoForge 21.1.249 · Java 21。`sable_speed_limit` 在逻辑服务端限制 Sable 2.0.7 的 Rapier 结构线速度。建议双端安装同版；不需要 Create 或 Aeronautics，无 Sable 时限速服务不启动。

## 指令与配置

- `/sablespeedlimit status`：任何玩家均可查看当前维度的名单模式、规则开关、曲线来源、端点和硬上限。也可指定完整 ID，例如 `/sablespeedlimit status minecraft:the_nether`。查询展示配置选择结果，不检测飞行器或保证物理后端在运行。
- `/sablespeedlimit reload`：权限等级 ≥ 2，异步重扫服务端 `config/sable_speed_limit/dimensions/` 下的维度 JSON，不重读主 TOML。收到排队提示后稍候，用 `status` 和服务端日志核对；重复 ID 会保留上一份完整快照。
- `config/sable_speed_limit/main.toml` 默认 `mode = "NONE"`，即不筛选维度；`BLACKLIST` 排除命中项，`WHITELIST` 只放行命中项。`patterns` 支持 `modid:*`、`*:id` 和 `*:*`。常规设置下保存即自动重载，不需要手动执行命令。
- 首次启动带 Sable 的服务端后，把 `dimensions/example.json` 复制为其他 `.json` 文件，再填写精确维度 ID。示例本身不生效。放行的维度可替换整条曲线，不会绕过黑白名单。

`segments` 接受 1～4 对 `[速度（格/模拟秒）, 抵消百分数]`，默认 `[[128,0],[340,60],[345,35],[1024,100]]`。只按入口速率抵消正净增速，最后一个速度另作硬上限。真实结构换位从信号到本系统下一次步末检查结束暂免两项限制。限速不保证避免穿墙或杜绝区块生成。

## 构建

```sh
# Windows
gradlew.bat build

# Linux / macOS
./gradlew build
```

首次构建需要下载依赖并准备 Minecraft 开发环境。构建成功后，产物为 `build/libs/sable_speed_limit-0.1.0.jar`。

## 工程布局

- `src/main/java/dev/sablespeedlimit/SableSpeedLimit.java`：唯一双端入口。
- `src/main/resources/META-INF/neoforge.mods.toml`：元数据模板，构建时按 `gradle.properties` 展开。
- `src/test/java/dev/sablespeedlimit/ModIdentityTest.java`：比对入口注解和处理后的元数据，不启动游戏。
- `build.gradle`：ModDevGradle 2.0.144、Java 21 工具链与 JUnit 测试；使用 Gradle 9.2.1 包装器。
