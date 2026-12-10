package dev.kizuna.meridian.combo;

/** 玩家的修改不合规：带上原因和相关的上限，命令和编辑页按原因显示各自语言的文字。 */
public final class ComboRejection extends IllegalArgumentException {
    /** 原因对应的语言键。 */
    public enum Reason {
        COMBOS_FULL("combos_full"),
        STEPS_FULL("steps_full"),
        DUPLICATE_NAME("duplicate_name"),
        INVALID_NAME("invalid_name");

        private final String suffix;

        Reason(String suffix) {
            this.suffix = suffix;
        }

        public String key() {
            // 语言文件里的完整键名。
            return "message.meridian_combo.reject." + suffix;
        }
    }

    private static final long serialVersionUID = 1L;
    private final Reason reason;
    private final int limit;

    ComboRejection(Reason reason, int limit) {
        // limit 是文字里要写的上限，没有上限的原因写 0。
        super(reason + " " + limit);
        this.reason = reason;
        this.limit = limit;
    }

    public Reason reason() {
        // 为什么不行。
        return reason;
    }

    public int limit() {
        // 相关的上限。
        return limit;
    }
}
