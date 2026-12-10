package dev.kizuna.meridian.combo;

/**
 * 连招的上限和节奏，写在本地配置里，越界按文件损坏处理。
 *
 * @param maxSteps 一条连招最多几式
 * @param maxCombos 一个分档最多存几条
 * @param idleResetMillis 左键连招多久不出手就回到第一式
 * @param stopAfterFailures 连着几式出不了就停
 */
public record ComboLimits(int maxSteps, int maxCombos, long idleResetMillis, int stopAfterFailures) {
    public static final int DEFAULT_MAX_STEPS = 6;
    public static final int DEFAULT_MAX_COMBOS = 8;
    public static final long DEFAULT_IDLE_RESET_MILLIS = 2000;
    public static final int DEFAULT_STOP_AFTER_FAILURES = 2;
    public static final ComboLimits DEFAULT = new ComboLimits(DEFAULT_MAX_STEPS, DEFAULT_MAX_COMBOS,
            DEFAULT_IDLE_RESET_MILLIS, DEFAULT_STOP_AFTER_FAILURES);
    private static final int STEPS_CEILING = 16;
    private static final int COMBOS_CEILING = 32;
    private static final long IDLE_FLOOR = 500;
    private static final long IDLE_CEILING = 10_000;
    private static final int FAILURES_CEILING = 8;

    public ComboLimits {
        // 每一项都有上下界，手改文件写出不合理的值时整份拒绝。
        within(maxSteps, 1, STEPS_CEILING, "max_steps");
        within(maxCombos, 1, COMBOS_CEILING, "max_combos");
        within(idleResetMillis, IDLE_FLOOR, IDLE_CEILING, "idle_reset_millis");
        within(stopAfterFailures, 1, FAILURES_CEILING, "stop_after_failures");
    }

    private static void within(long value, long minimum, long maximum, String field) {
        // 越界说明是哪一项，便于玩家改回。
        if (value < minimum || value > maximum) {
            throw new IllegalArgumentException(field + " 应在 " + minimum + "–" + maximum + " 之间");
        }
    }
}
