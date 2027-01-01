package fi.dy.masa.litematica.util;

import fi.dy.masa.litematica.util.PrinterSpoofState.RestoreAngles;
import fi.dy.masa.litematica.util.PrinterSpoofState.Route;
import fi.dy.masa.litematica.util.PrinterSpoofState.StepResult;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PrinterSpoofStateTest
{
    @Test
    void routingImmediateVsDeferredVsRiding()
    {
        assertEquals(Route.NONE, PrinterSpoofState.chooseRoute(false, false, true, false));
        assertEquals(Route.NONE, PrinterSpoofState.chooseRoute(false, true, false, true));

        assertEquals(Route.IMMEDIATE_RESEND, PrinterSpoofState.chooseRoute(true, true, true, false));
        assertEquals(Route.IMMEDIATE_RESEND, PrinterSpoofState.chooseRoute(true, true, true, true));
        assertEquals(Route.IMMEDIATE_RESEND, PrinterSpoofState.chooseRoute(true, false, false, false));
        assertEquals(Route.IMMEDIATE_RESEND, PrinterSpoofState.chooseRoute(true, false, false, true));

        assertEquals(Route.DEFERRED_HEAD_YAW, PrinterSpoofState.chooseRoute(true, false, true, false));

        assertTrue(PrinterSpoofState.shouldDeferWhileRiding(true, false, true, true));
        assertFalse(PrinterSpoofState.shouldDeferWhileRiding(true, true, true, true));
        assertFalse(PrinterSpoofState.shouldDeferWhileRiding(true, false, false, true));
        assertFalse(PrinterSpoofState.shouldDeferWhileRiding(true, false, true, false));
        assertEquals(Route.NONE, PrinterSpoofState.chooseRoute(true, false, true, true));
    }

    @Test
    void twoTickCountdownToReady()
    {
        PrinterSpoofState state = new PrinterSpoofState();
        assertFalse(state.isWaiting());
        assertEquals(StepResult.NOT_WAITING, state.tickWaiting(0.0F, 0.0F, 1L, false, true));

        state.beginDeferred(-90.0F, 0.0F, 0.0F, 5.0F, 7L);
        assertTrue(state.isWaiting());
        assertTrue(state.isSpoofPacketSent());
        assertEquals(2, state.getTicksRemaining());
        assertEquals(-90.0F, state.getTargetYaw());
        assertEquals(0.0F, state.getTargetPitch());

        assertEquals(StepResult.WAIT_MORE, state.tickWaiting(10.0F, 5.0F, 7L, false, true, false));
        assertTrue(state.isWaiting());
        assertTrue(state.shouldResendSpoof());
        assertEquals(1, state.getTicksRemaining());

        assertEquals(StepResult.READY, state.tickWaiting(15.0F, 8.0F, 7L, false, true, false));
        assertFalse(state.isWaiting());
        assertFalse(state.shouldResendSpoof());
        assertTrue(state.consumeRestoreNeeded(7L));
        assertFalse(state.consumeRestoreNeeded(7L));
    }

    @Test
    void waitMoreResendsDuringCooldownAndCooldownBlockedReadyCancels()
    {
        PrinterSpoofState state = new PrinterSpoofState();
        state.beginDeferred(90.0F, 0.0F, 0.0F, 0.0F, 9L);

        // Even while cooldown-blocked, WAIT_MORE runs checks and requests resend every tick.
        assertEquals(StepResult.WAIT_MORE, state.tickWaiting(5.0F, 0.0F, 9L, false, true, true));
        assertTrue(state.shouldResendSpoof());

        // When READY arrives while still cooldown-blocked, cancel cleanly and restore current look.
        assertEquals(StepResult.CANCELLED, state.tickWaiting(8.0F, 2.0F, 9L, false, true, true));
        assertFalse(state.isWaiting());
        assertFalse(state.shouldResendSpoof());
        assertTrue(state.consumeRestoreNeeded(9L));

        // Camera turn during cooldown-blocked waiting must also cancel immediately.
        state.beginDeferred(90.0F, 0.0F, 0.0F, 0.0F, 10L);
        assertEquals(StepResult.CANCELLED, state.tickWaiting(50.0F, 0.0F, 10L, false, true, true));
        assertFalse(state.shouldResendSpoof());
        assertTrue(state.consumeRestoreNeeded(10L));
    }

    @Test
    void cameraTurnCancelsAndRestoresCurrentLook()
    {
        PrinterSpoofState state = new PrinterSpoofState();
        state.beginDeferred(180.0F, 0.0F, 170.0F, 0.0F, 3L);

        // Wrapping across +/-180° is a small turn (20°), must NOT cancel.
        assertEquals(StepResult.WAIT_MORE, state.tickWaiting(-170.0F, 0.0F, 3L, false, true));

        // Turning beyond 35° cancels immediately and requests restore on same generation.
        assertEquals(StepResult.CANCELLED, state.tickWaiting(-130.0F, 0.0F, 3L, false, true));
        assertFalse(state.isWaiting());
        assertTrue(state.consumeRestoreNeeded(3L));

        RestoreAngles restore = PrinterSpoofState.computeRestoreAngles(-130.0F, 12.5F);
        assertEquals(-130.0F, restore.yaw());
        assertEquals(12.5F, restore.pitch());

        state.beginDeferred(90.0F, 0.0F, 0.0F, 0.0F, 4L);
        assertEquals(StepResult.CANCELLED, state.tickWaiting(0.0F, 40.0F, 4L, false, true));
        assertTrue(state.consumeRestoreNeeded(4L));
    }

    @Test
    void abortOnVehicleTargetInvalidOrServerJoinChange()
    {
        PrinterSpoofState state = new PrinterSpoofState();

        state.beginDeferred(0.0F, 90.0F, 0.0F, 0.0F, 5L);
        assertEquals(StepResult.CANCELLED, state.tickWaiting(0.0F, 0.0F, 5L, true, true));
        assertTrue(state.consumeRestoreNeeded(5L));

        state.beginDeferred(0.0F, 90.0F, 0.0F, 0.0F, 5L);
        assertEquals(StepResult.CANCELLED, state.tickWaiting(0.0F, 0.0F, 5L, false, false));
        assertTrue(state.consumeRestoreNeeded(5L));

        // Server join generation change must NOT send a stale restore packet.
        state.beginDeferred(0.0F, 90.0F, 0.0F, 0.0F, 5L);
        assertEquals(StepResult.CANCELLED, state.tickWaiting(0.0F, 0.0F, 6L, false, true));
        assertFalse(state.consumeRestoreNeeded(6L));

        state.beginDeferred(0.0F, 90.0F, 0.0F, 0.0F, 7L);
        state.clear();
        assertFalse(state.isWaiting());
        assertFalse(state.consumeRestoreNeeded(7L));
    }

    @Test
    void rejectedInteractionStillConsumesIntervalBudget()
    {
        assertTrue(PrinterSpoofState.shouldConsumeInterval(true, false));
        assertTrue(PrinterSpoofState.shouldConsumeInterval(true, true));
        assertTrue(PrinterSpoofState.shouldConsumeInterval(false, true));
        assertFalse(PrinterSpoofState.shouldConsumeInterval(false, false));
    }
}
