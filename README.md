# Star Music SDK

Star Music 客户端与前后端之间的桥接 SDK：

- `sdk/star-music-protocol`：线上 DTO、路径与字段限制，只依赖 kotlinx-serialization。
- `sdk/star-music-sdk`：认证、会话、曲库、播放与上传客户端 API；传输和存储由宿主注入。

## Maven 坐标

```text
com.zxhhyj:star-music-protocol
com.zxhhyj:star-music-sdk
com.zxhhyj:star-music-protocol-ohos
com.zxhhyj:star-music-sdk-ohos
```

标准变体由根构建发布；OpenHarmony 变体由 `ohos/` 构建发布。制品统一合入 [winlean/maven-repo](https://winlean.github.io/maven-repo)。

## 发布

推送到 `main` 会更新 `0.1.0-SNAPSHOT`；使用 `vX.Y.Z` 或 `sdk-vX.Y.Z` 标签触发正式版发布流水线：

```bash
git tag v0.1.2
git push origin refs/tags/v0.1.2
```

## 本地验证

```bash
./gradlew :sdk:star-music-protocol:jvmTest :sdk:star-music-sdk:jvmTest
```

## 许可证

本项目使用 Apache License 2.0，详见 [LICENSE](LICENSE)。
