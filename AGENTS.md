# 仓库协作约定

- 本仓负责 Minecraft Java 版 26.2 的连招：玩家把学会的式编成连招，存在客户端本地；战斗架势里左键一式接一式（开关模式），数字键一按出完一条（触发模式）。
- 连招只替玩家按键：每一式都是战斗界面的普通施放请求（`CombatPresses`），能不能出、费用、冷却、伤害、承接全由功法服务和身体宿主裁定。不加伤害、不打折、不改费用。
- 只用战斗界面仓的公开口子（左键占用、按键回执、数字键拦截、HUD 两块、分档键、`ProtectedJsonFile`），不读它的内部类；不认识自动攻击附属，左键互斥由战斗界面的左键登记处理。
- 编辑窗口可以由别的模组加页：入口 `meridian_combo_page`，公开接口只有 `dev.kizuna.meridian.combo.client.api` 这个包，改它要顾到自动攻击附属的设置页。
- 纯逻辑（连招数据、文件格式、执行状态机）放 `src/main/java`，不引用 Minecraft；客户端接线放 `src/client/java`。
- Meridian 各附属按完整装配运行；不得添加缺少必需附属时的替代路径、降级或可选依赖判断。
- 简体中文沟通、文档与函数内意图注释；公开标识符用英文。文档唯一编辑源为 `docs/wiki/`，README 仅作入口。
- 未获授权不提交、推送或远端建仓。许可为 PolyForm Noncommercial 1.0.0，保留第三方许可。

## 构建和测试

构建、测试一律走工作区的 `kz`（`~/Code/Kizuna-remote-session/scripts/kz`），不直接运行 `./gradlew`。细则以 `~/Code/Kizuna-remote-session/handoff/codex-worker-rules.md` 为准，动手前先读。

- 单测与构建：`kz test ~/Code/<本仓的 worktree>`（要带战斗界面的 worktree 时加 `--with`）
- 客户端测试：`kz client ~/Code/<本仓的 worktree> combo`
- 不提交、不推送；在自己的 worktree（`~/Code/wt-*`）里改，不改主目录。
