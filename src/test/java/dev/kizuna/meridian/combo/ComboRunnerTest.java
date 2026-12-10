package dev.kizuna.meridian.combo;

import org.junit.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.*;

/** 连招状态机：假时钟、假发包，覆盖左键点按与按住、空闲回到第一式、触发一键一条、跳过与停止、打断。 */
public final class ComboRunnerTest {
    private static final String A = "sample:a";
    private static final String B = "sample:b";
    private static final String C = "sample:c";
    private static final Combo ABC = new Combo(1, "三式", List.of(A, B, C));
    private static final Combo OTHER = new Combo(2, "另一条", List.of(C, A));
    private static final long T0 = 10_000;
    private static final long TICK = 50;

    /** 记下发了哪几式；busy 和 usable 由测试摆。 */
    private static final class FakePort implements ComboRunner.Port {
        final List<String> sent = new ArrayList<>();
        final Set<String> busy = new HashSet<>();
        final Set<String> unusable = new HashSet<>();
        final Set<String> refused = new HashSet<>();
        long lastTicket;

        @Override
        public long press(String techniqueId) {
            sent.add(techniqueId);
            if (refused.contains(techniqueId)) {
                return 0;
            }
            lastTicket++;
            return lastTicket;
        }

        boolean occupied;

        @Override
        public boolean occupied() {
            return occupied;
        }

        @Override
        public boolean busy(String techniqueId) {
            return busy.contains(techniqueId);
        }

        @Override
        public boolean usable(String techniqueId) {
            return !unusable.contains(techniqueId);
        }
    }

    private final FakePort port = new FakePort();
    private final ComboRunner runner = new ComboRunner(port, ComboLimits.DEFAULT);

    @Test
    public void singleClickSendsOneStepAndWaitsForItsOutcome() {
        // 点一下只发第一式；没回音之前再怎么推都不发第二式。
        runner.leftClick(ABC, 1, ComboRunner.Hold.UP, T0);
        runner.tick(T0 + TICK);
        assertEquals(List.of(A), port.sent);
        runner.result(port.lastTicket, ComboRunner.Outcome.STARTED, T0 + TICK);
        runner.leftClick(ABC, 0, ComboRunner.Hold.UP, T0 + TICK * 2);
        assertEquals(List.of(A), port.sent);
        runner.leftClick(ABC, 1, ComboRunner.Hold.UP, T0 + TICK * 3);
        assertEquals(List.of(A, B), port.sent);
    }

    @Test
    public void extraClicksWhileWaitingAreRememberedOnlyOnce() {
        // 等待中连点三下只记一次，不抢发。
        runner.leftClick(ABC, 1, ComboRunner.Hold.UP, T0);
        runner.leftClick(ABC, 3, ComboRunner.Hold.UP, T0 + TICK);
        runner.result(port.lastTicket, ComboRunner.Outcome.STARTED, T0 + TICK * 2);
        runner.result(port.lastTicket, ComboRunner.Outcome.STARTED, T0 + TICK * 3);
        runner.tick(T0 + TICK * 4);
        assertEquals(List.of(A, B), port.sent);
    }

    @Test
    public void holdingChainsStepsAndWaitsWhileBusy() {
        // 按住一式接一式；下一式还会被挡住时不发，挡住解除再发；出完绕回第一式。
        runner.leftClick(ABC, 1, ComboRunner.Hold.DOWN, T0);
        port.busy.add(B);
        runner.result(port.lastTicket, ComboRunner.Outcome.STARTED, T0 + TICK);
        runner.leftClick(ABC, 0, ComboRunner.Hold.DOWN, T0 + TICK * 2);
        assertEquals(List.of(A), port.sent);
        port.busy.clear();
        runner.leftClick(ABC, 0, ComboRunner.Hold.DOWN, T0 + TICK * 3);
        runner.result(port.lastTicket, ComboRunner.Outcome.STARTED, T0 + TICK * 4);
        runner.result(port.lastTicket, ComboRunner.Outcome.STARTED, T0 + TICK * 5);
        assertEquals(List.of(A, B, C, A), port.sent);
    }

    @Test
    public void idleLongEnoughStartsOverFromTheFirstStep() {
        // 第一式出完后歇满两秒，下一下从第一式起；差一毫秒还接第二式。
        runner.leftClick(ABC, 1, ComboRunner.Hold.UP, T0);
        runner.result(port.lastTicket, ComboRunner.Outcome.STARTED, T0);
        runner.leftClick(ABC, 1, ComboRunner.Hold.UP, T0 + ComboLimits.DEFAULT_IDLE_RESET_MILLIS - 1);
        runner.result(port.lastTicket, ComboRunner.Outcome.STARTED, T0 + ComboLimits.DEFAULT_IDLE_RESET_MILLIS);
        long later = T0 + ComboLimits.DEFAULT_IDLE_RESET_MILLIS * 2;
        runner.leftClick(ABC, 1, ComboRunner.Hold.UP, later);
        assertEquals(List.of(A, B, A), port.sent);
    }

    @Test
    public void longCastDoesNotCountAsIdle() {
        // 第一式放了三秒（比空闲重置还长），这期间点的一下在收招后接第二式，不从头来。
        long castMillis = ComboLimits.DEFAULT_IDLE_RESET_MILLIS + ComboLimits.DEFAULT_IDLE_RESET_MILLIS / 2;
        runner.leftClick(ABC, 1, ComboRunner.Hold.UP, T0);
        runner.result(port.lastTicket, ComboRunner.Outcome.STARTED, T0);
        port.occupied = true;
        port.busy.add(B);
        for (long now = T0; now <= T0 + castMillis; now += TICK) {
            runner.tick(now);
        }
        runner.leftClick(ABC, 1, ComboRunner.Hold.UP, T0 + castMillis);
        port.occupied = false;
        port.busy.clear();
        runner.tick(T0 + castMillis + TICK);
        assertEquals(List.of(A, B), port.sent);
    }

    @Test
    public void progressShowsTheStepBeingCastUntilItEnds() {
        // 第一式起手后本人还在放：进度写第一式；放完才改写成接下来的第二式。
        runner.leftClick(ABC, 1, ComboRunner.Hold.UP, T0);
        assertEquals(1, runner.progress().orElseThrow().step());
        runner.result(port.lastTicket, ComboRunner.Outcome.STARTED, T0 + TICK);
        port.occupied = true;
        runner.tick(T0 + TICK * 2);
        assertEquals(1, runner.progress().orElseThrow().step());
        port.occupied = false;
        runner.tick(T0 + TICK * 3);
        assertEquals(2, runner.progress().orElseThrow().step());
    }

    @Test
    public void triggerRunsTheWholeComboOnce() {
        // 一按出完三式就停，不绕回。
        runner.trigger(ABC, T0);
        for (int step = 0; step < ABC.steps().size(); step++) {
            runner.result(port.lastTicket, ComboRunner.Outcome.STARTED, T0 + TICK * step);
        }
        runner.tick(T0 + TICK * ABC.steps().size());
        assertEquals(List.of(A, B, C), port.sent);
        assertEquals(ComboRunner.Activity.IDLE, runner.progress().orElseThrow().activity());
    }

    @Test
    public void triggerSkipsOneFailedStepAndStopsAfterTwoInARow() {
        // 中途一式被拒：跳过接着出下一式；连着两式出不了就停，并提示一次。
        var four = new Combo(3, "四式", List.of(A, B, C, A));
        runner.trigger(four, T0);
        runner.result(port.lastTicket, ComboRunner.Outcome.FAILED, T0 + TICK);
        assertEquals(List.of(A, B), port.sent);
        runner.result(port.lastTicket, ComboRunner.Outcome.STARTED, T0 + TICK * 2);
        runner.result(port.lastTicket, ComboRunner.Outcome.FAILED, T0 + TICK * 3);
        runner.result(port.lastTicket, ComboRunner.Outcome.FAILED, T0 + TICK * 4);
        runner.tick(T0 + TICK * 5);
        assertEquals(List.of(A, B, C, A), port.sent);
        assertEquals(ComboRunner.Notice.STOPPED_AFTER_FAILURES, runner.takeNotice().orElseThrow());
        assertTrue(runner.takeNotice().isEmpty());
    }

    @Test
    public void unusableStepsAreSkippedWithoutCountingAsFailures() {
        // 没学会的一步直接跳过，不算失败次数。
        port.unusable.add(B);
        runner.trigger(ABC, T0);
        runner.result(port.lastTicket, ComboRunner.Outcome.STARTED, T0 + TICK);
        assertEquals(List.of(A, C), port.sent);
    }

    @Test
    public void comboWithNothingUsableTellsThePlayer() {
        // 一式都出不了：不发包，提示。
        port.unusable.addAll(ABC.steps());
        runner.trigger(ABC, T0);
        assertEquals(List.of(), port.sent);
        assertEquals(ComboRunner.Notice.NOTHING_USABLE, runner.takeNotice().orElseThrow());
    }

    @Test
    public void sameTriggerKeyAgainStopsTheRest() {
        // 跑到一半再按同一键：剩下的不出。
        runner.trigger(ABC, T0);
        runner.trigger(ABC, T0 + TICK);
        runner.result(port.lastTicket, ComboRunner.Outcome.STARTED, T0 + TICK * 2);
        runner.tick(T0 + TICK * 3);
        assertEquals(List.of(A), port.sent);
    }

    @Test
    public void anotherTriggerKeyStartsItsOwnComboFromTheTop() {
        // 换一条：旧的停，新的从第一式起；旧票的回音不再推进。
        runner.trigger(ABC, T0);
        long oldTicket = port.lastTicket;
        runner.trigger(OTHER, T0 + TICK);
        runner.result(oldTicket, ComboRunner.Outcome.STARTED, T0 + TICK * 2);
        assertEquals(List.of(A, C), port.sent);
        runner.result(port.lastTicket, ComboRunner.Outcome.STARTED, T0 + TICK * 3);
        assertEquals(List.of(A, C, A), port.sent);
    }

    @Test
    public void manualSlotPressInterruptsTrigger() {
        // 手按别的槽打断触发序列。
        runner.trigger(ABC, T0);
        runner.interrupt();
        runner.tick(T0 + TICK);
        assertEquals(List.of(A), port.sent);
    }

    @Test
    public void leftClickAfterRepeatedFailuresWaitsForRelease() {
        // 左键模式连着两式出不了：回到第一式，按住也不再发，松开再按才继续。
        runner.leftClick(ABC, 1, ComboRunner.Hold.DOWN, T0);
        runner.result(port.lastTicket, ComboRunner.Outcome.FAILED, T0 + TICK);
        runner.result(port.lastTicket, ComboRunner.Outcome.FAILED, T0 + TICK * 2);
        runner.leftClick(ABC, 0, ComboRunner.Hold.DOWN, T0 + TICK * 3);
        assertEquals(List.of(A, B), port.sent);
        runner.leftClick(ABC, 0, ComboRunner.Hold.UP, T0 + TICK * 4);
        runner.leftClick(ABC, 1, ComboRunner.Hold.DOWN, T0 + TICK * 5);
        assertEquals(List.of(A, B, A), port.sent);
    }

    @Test
    public void localRefusalCountsAsFailure() {
        // 本地就发不出去（没连接）也算出不了，两式后停。
        port.refused.addAll(ABC.steps());
        runner.trigger(ABC, T0);
        assertEquals(List.of(A, B), port.sent);
        assertEquals(ComboRunner.Notice.STOPPED_AFTER_FAILURES, runner.takeNotice().orElseThrow());
    }
}
