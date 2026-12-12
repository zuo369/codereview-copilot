package cn.csu.crc.scan;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 扫描状态机（说明书流程二：QUEUED → CONTEXT_BUILD → ANALYZING → REPORTING → DONE / FAILED）。 */
class ScanStatusTest {

    @Test
    void happyPathChain() {
        assertTrue(ScanStatus.QUEUED.canTransitionTo(ScanStatus.CONTEXT_BUILD));
        assertTrue(ScanStatus.CONTEXT_BUILD.canTransitionTo(ScanStatus.ANALYZING));
        assertTrue(ScanStatus.ANALYZING.canTransitionTo(ScanStatus.REPORTING));
        assertTrue(ScanStatus.REPORTING.canTransitionTo(ScanStatus.DONE));
    }

    @Test
    void anyNonTerminalCanFail() {
        assertTrue(ScanStatus.QUEUED.canTransitionTo(ScanStatus.FAILED));
        assertTrue(ScanStatus.CONTEXT_BUILD.canTransitionTo(ScanStatus.FAILED));
        assertTrue(ScanStatus.ANALYZING.canTransitionTo(ScanStatus.FAILED));
        assertTrue(ScanStatus.REPORTING.canTransitionTo(ScanStatus.FAILED));
    }

    @Test
    void skipStagesIsIllegal() {
        assertFalse(ScanStatus.QUEUED.canTransitionTo(ScanStatus.ANALYZING));
        assertFalse(ScanStatus.QUEUED.canTransitionTo(ScanStatus.DONE));
        assertFalse(ScanStatus.CONTEXT_BUILD.canTransitionTo(ScanStatus.REPORTING));
        assertFalse(ScanStatus.ANALYZING.canTransitionTo(ScanStatus.DONE));
    }

    @Test
    void sameStateIsIllegal() {
        for (ScanStatus status : ScanStatus.values()) {
            assertFalse(status.canTransitionTo(status), "同状态迁移应非法：" + status);
        }
    }

    @Test
    void terminalStatesAreFinal() {
        assertTrue(ScanStatus.DONE.isTerminal());
        assertTrue(ScanStatus.FAILED.isTerminal());
        for (ScanStatus next : ScanStatus.values()) {
            assertFalse(ScanStatus.DONE.canTransitionTo(next));
            assertFalse(ScanStatus.FAILED.canTransitionTo(next));
        }
    }

    @Test
    void nullTargetIsIllegal() {
        assertFalse(ScanStatus.QUEUED.canTransitionTo(null));
    }
}
