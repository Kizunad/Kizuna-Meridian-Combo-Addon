package dev.kizuna.meridian.combo;

import java.util.Optional;

/**
 * 把一条连招一式一式发出去的状态机，左键连招（开关模式）和数字键一键一条（触发模式）共用。
 * 一式发出后等它起手、被拒或超时，再等下一式不被「正在运功」挡住才发下一式，不抢发；能不能出、耗多少全由服务端裁定。
 * 纯 Java，时钟和发包都由调用方给，单测用假时钟、假发包。同一时刻只跑一条。
 */
public final class ComboRunner {
    public enum Mode { LEFT_CLICK, TRIGGER }

    public enum Outcome { STARTED, FAILED }

    public enum Hold { DOWN, UP }

    /** 需要告诉玩家的事；文字由客户端按语言键显示。 */
    public enum Notice { STOPPED_AFTER_FAILURES, NOTHING_USABLE }

    /** 替状态机发包、问状态的一端。 */
    public interface Port {
        /** 发一式，返回票号；没发出去返回 0。 */
        long press(String techniqueId);

        /** 本人正放着一式还没到收招段。左键连招的空闲计时从这之后才开始算。 */
        boolean occupied();

        /** 现在发这一式会不会被正在放的式挡住。 */
        boolean busy(String techniqueId);

        /** 这一式现在算不算这条连招里的有效一步（学会了、不是守式）。 */
        boolean usable(String techniqueId);
    }

    /** HUD 读的进度：step 从 1 数；本人还在放刚起手的一式时是它，否则是下一个要出的那一式。 */
    public record Progress(Combo combo, Mode mode, int step, Activity activity) { }

    public enum Activity { RUNNING, IDLE }

    /** 没有正在放的一式。 */
    private static final int NONE = -1;

    private final Port port;
    private ComboLimits limits;
    private Combo combo;
    private Mode mode = Mode.LEFT_CLICK;
    private int next;
    /** 刚起手、本人还在放着的那一式的下标，进度行在它放完前显示它；没有时为 {@link #NONE}。 */
    private int casting = NONE;
    private long pending;
    private int failures;
    /** 左键连招最后一次「有事」的时刻：上一式有了回执，或者本人还在放着式。空闲重置从这里算起。 */
    private long lastActiveMillis;
    private int queuedClicks;
    private Hold hold = Hold.UP;
    private boolean awaitingRelease;
    private boolean triggerRunning;
    private Notice notice;

    public ComboRunner(Port port, ComboLimits limits) {
        // 端口和上限由客户端入口给；上限随配置重读可换。
        this.port = port;
        this.limits = limits;
    }

    public void limits(ComboLimits next) {
        // 重读配置后换上新的上限，不打断正在跑的序列。
        limits = next;
    }

    public void leftClick(Combo selected, int clicks, Hold held, long nowMillis) {
        // 开关模式的左键：点一下记一次（最多记一次，不抢发），按住就一式接一式；换了左键连招或正在跑触发序列都先停掉。
        if (mode != Mode.LEFT_CLICK || combo == null || combo.id() != selected.id()) {
            restart(selected, Mode.LEFT_CLICK);
        }
        combo = selected;
        if (awaitingRelease && held == Hold.UP && clicks == 0) {
            awaitingRelease = false;
        }
        if (clicks > 0 && !awaitingRelease) {
            queuedClicks = 1;
        }
        hold = held;
        pump(nowMillis);
    }

    public void trigger(Combo selected, long nowMillis) {
        // 触发模式：同一条正在跑时再按一次 = 停；否则从第一式起把整条跑一遍。
        if (mode == Mode.TRIGGER && triggerRunning && combo != null && combo.id() == selected.id()) {
            stop();
            return;
        }
        restart(selected, Mode.TRIGGER);
        triggerRunning = true;
        pump(nowMillis);
    }

    public void interrupt() {
        // 玩家手按了别的槽：停掉触发序列，左键记着的那一次也作废；已发出的那一式由服务端照常处理。
        triggerRunning = false;
        queuedClicks = 0;
        pending = 0;
        casting = NONE;
    }

    public void stop() {
        // 退出架势、断线、关掉开关：全部归零，下次从第一式起。
        interrupt();
        combo = null;
        next = 0;
        failures = 0;
        hold = Hold.UP;
        awaitingRelease = false;
    }

    public void tick(long nowMillis) {
        // 每个客户端 tick 推一次：上一式出完了就发下一式。本人还在放式时空闲计时不走。
        if (port.occupied()) {
            lastActiveMillis = nowMillis;
        }
        pump(nowMillis);
    }

    public void result(long ticket, Outcome outcome, long nowMillis) {
        // 只认自己最后发出的那张票；起手清零失败数，出不了累计，连着够数就停。
        if (ticket == 0 || ticket != pending) {
            return;
        }
        resolve(outcome, nowMillis);
    }

    private void resolve(Outcome outcome, long nowMillis) {
        // 结掉当前这一式，推进到下一式。
        pending = 0;
        lastActiveMillis = nowMillis;
        casting = NONE;
        if (outcome == Outcome.STARTED) {
            failures = 0;
            casting = next;
        } else {
            failures++;
        }
        next++;
        if (failures >= limits.stopAfterFailures()) {
            halt(Notice.STOPPED_AFTER_FAILURES);
            return;
        }
        if (next >= combo.steps().size()) {
            finishRound();
        }
        pump(nowMillis);
    }

    public Optional<Progress> progress() {
        // 没有在用的连招时为空。
        if (combo == null || combo.steps().isEmpty()) {
            return Optional.empty();
        }
        var activity = Activity.IDLE;
        if (pending != 0 || triggerRunning) {
            activity = Activity.RUNNING;
        }
        return Optional.of(new Progress(combo, mode, shownStep() + 1, activity));
    }

    private int shownStep() {
        // 进度行显示的那一式：本人还在放刚起手的一式时显示它，否则显示接下来要出的一式。
        if (pending == 0 && casting != NONE && port.occupied()) {
            return casting;
        }
        return Math.min(next, combo.steps().size() - 1);
    }

    public Optional<Notice> takeNotice() {
        // 取走一次就清掉，同一件事只提示一次。
        Optional<Notice> taken = Optional.ofNullable(notice);
        notice = null;
        return taken;
    }

    private void restart(Combo selected, Mode nextMode) {
        // 换连招或换模式：从第一式起，旧序列已发出的票不再认。
        interrupt();
        combo = selected;
        mode = nextMode;
        next = 0;
        failures = 0;
        awaitingRelease = false;
    }

    private void pump(long nowMillis) {
        // 有票在等、没有许可、或者下一式还会被挡住时都不发。
        if (combo == null || pending != 0 || !permitted()) {
            return;
        }
        if (mode == Mode.LEFT_CLICK && next > 0 && nowMillis - lastActiveMillis >= limits.idleResetMillis()) {
            next = 0;
        }
        int step = nextUsable();
        if (step < 0 && mode == Mode.TRIGGER && next > 0) {
            // 后面剩下的都是失效的步：这一遍已经出过几式，安静结束。
            finishRound();
            return;
        }
        if (step < 0) {
            halt(Notice.NOTHING_USABLE);
            return;
        }
        next = step;
        String technique = combo.steps().get(step);
        if (port.busy(technique)) {
            return;
        }
        queuedClicks = Math.max(0, queuedClicks - 1);
        long ticket = port.press(technique);
        if (ticket == 0) {
            // 本地就发不出去（断线、没学会）也算这一式出不了。
            resolve(Outcome.FAILED, nowMillis);
            return;
        }
        pending = ticket;
    }

    private boolean permitted() {
        // 触发模式跑到底为止；左键模式要么记着一次点击，要么正按住而且不在等松开。
        if (mode == Mode.TRIGGER) {
            return triggerRunning;
        }
        return !awaitingRelease && (queuedClicks > 0 || hold == Hold.DOWN);
    }

    private int nextUsable() {
        // 从当前位置往后找第一式有效的；左键模式到头绕回第一式，触发模式到头就算跑完。没有有效的一式返回 -1。
        int size = combo.steps().size();
        for (int offset = 0; offset < size; offset++) {
            int index = next + offset;
            if (index >= size && mode == Mode.TRIGGER) {
                return -1;
            }
            int wrapped = index % size;
            if (port.usable(combo.steps().get(wrapped))) {
                return wrapped;
            }
        }
        return -1;
    }

    private void finishRound() {
        // 一条出完：触发模式结束；左键模式回到第一式接着等。
        next = 0;
        if (mode == Mode.TRIGGER) {
            triggerRunning = false;
        }
    }

    private void halt(Notice reason) {
        // 连着出不了或一式都出不了：停下并提示；左键模式回到第一式，要松开左键再按才继续。
        notice = reason;
        next = 0;
        failures = 0;
        queuedClicks = 0;
        triggerRunning = false;
        if (mode == Mode.LEFT_CLICK) {
            awaitingRelease = true;
        }
    }
}
