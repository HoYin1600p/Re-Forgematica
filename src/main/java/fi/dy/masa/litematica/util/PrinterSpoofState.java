package fi.dy.masa.litematica.util;

public final class PrinterSpoofState
{
    public static final int DEFAULT_HEAD_YAW_SETTLE_TICKS = 2;
    public static final float DEFAULT_CAMERA_TURN_CANCEL_DEGREES = 35.0F;

    private Phase phase = Phase.IDLE;
    private int ticksRemaining;
    private float targetYaw;
    private float targetPitch;
    private float initialCameraYaw;
    private float initialCameraPitch;
    private long joinGeneration = Long.MIN_VALUE;
    private boolean spoofPacketSent;
    private boolean resendRequired;

    public enum Route
    {
        NONE,
        IMMEDIATE_RESEND,
        DEFERRED_HEAD_YAW
    }

    public enum Phase
    {
        IDLE,
        WAITING
    }

    public enum StepResult
    {
        NOT_WAITING,
        WAIT_MORE,
        READY,
        CANCELLED
    }

    public record RestoreAngles(float yaw, float pitch)
    {
    }

    public static boolean shouldDeferWhileRiding(boolean needsRotationSpoof, boolean usesProtocolFacing,
                                                 boolean readsPlayerLookDirection, boolean inVehicle)
    {
        return needsRotationSpoof && usesProtocolFacing == false && readsPlayerLookDirection && inVehicle;
    }

    public static Route chooseRoute(boolean needsRotationSpoof, boolean usesProtocolFacing,
                                    boolean readsPlayerLookDirection, boolean inVehicle)
    {
        if (needsRotationSpoof == false)
        {
            return Route.NONE;
        }

        if (usesProtocolFacing || readsPlayerLookDirection == false)
        {
            return Route.IMMEDIATE_RESEND;
        }

        if (inVehicle)
        {
            return Route.NONE;
        }

        return Route.DEFERRED_HEAD_YAW;
    }

    public static RestoreAngles computeRestoreAngles(float currentYaw, float currentPitch)
    {
        return new RestoreAngles(currentYaw, currentPitch);
    }

    public static boolean shouldConsumeInterval(boolean interactionPacketSent, boolean accepted)
    {
        return interactionPacketSent || accepted;
    }

    public Phase getPhase()
    {
        return this.phase;
    }

    public boolean isWaiting()
    {
        return this.phase == Phase.WAITING;
    }

    public int getTicksRemaining()
    {
        return this.ticksRemaining;
    }

    public float getTargetYaw()
    {
        return this.targetYaw;
    }

    public float getTargetPitch()
    {
        return this.targetPitch;
    }

    public boolean isSpoofPacketSent()
    {
        return this.spoofPacketSent;
    }

    public boolean shouldResendSpoof()
    {
        return this.resendRequired;
    }

    public void beginDeferred(float targetYaw, float targetPitch,
                              float cameraYaw, float cameraPitch,
                              long joinGeneration)
    {
        this.phase = Phase.WAITING;
        this.ticksRemaining = DEFAULT_HEAD_YAW_SETTLE_TICKS;
        this.targetYaw = targetYaw;
        this.targetPitch = targetPitch;
        this.initialCameraYaw = cameraYaw;
        this.initialCameraPitch = cameraPitch;
        this.joinGeneration = joinGeneration;
        this.spoofPacketSent = true;
        this.resendRequired = false;
    }

    public StepResult tickWaiting(float currentCameraYaw, float currentCameraPitch,
                                  long currentJoinGeneration, boolean inVehicle, boolean targetValid)
    {
        return this.tickWaiting(currentCameraYaw, currentCameraPitch, currentJoinGeneration, inVehicle, targetValid, false);
    }

    public StepResult tickWaiting(float currentCameraYaw, float currentCameraPitch,
                                  long currentJoinGeneration, boolean inVehicle,
                                  boolean targetValid, boolean cooldownBlocked)
    {
        if (this.phase != Phase.WAITING)
        {
            this.resendRequired = false;
            return StepResult.NOT_WAITING;
        }

        if (currentJoinGeneration != this.joinGeneration || inVehicle || targetValid == false)
        {
            this.phase = Phase.IDLE;
            this.ticksRemaining = 0;
            this.resendRequired = false;
            return StepResult.CANCELLED;
        }

        float yawDelta = PrinterPlacementMath.absAngleDeltaDegrees(this.initialCameraYaw, currentCameraYaw);
        float pitchDelta = Math.abs(PrinterPlacementMath.clampPitch(currentCameraPitch) -
                                    PrinterPlacementMath.clampPitch(this.initialCameraPitch));

        if (yawDelta > DEFAULT_CAMERA_TURN_CANCEL_DEGREES || pitchDelta > DEFAULT_CAMERA_TURN_CANCEL_DEGREES)
        {
            this.phase = Phase.IDLE;
            this.ticksRemaining = 0;
            this.resendRequired = false;
            return StepResult.CANCELLED;
        }

        if (--this.ticksRemaining > 0)
        {
            this.resendRequired = true;
            return StepResult.WAIT_MORE;
        }

        this.phase = Phase.IDLE;
        this.ticksRemaining = 0;
        this.resendRequired = false;

        if (cooldownBlocked)
        {
            return StepResult.CANCELLED;
        }

        return StepResult.READY;
    }

    public boolean consumeRestoreNeeded(long currentJoinGeneration)
    {
        boolean needed = this.spoofPacketSent && this.joinGeneration == currentJoinGeneration;
        this.spoofPacketSent = false;
        this.phase = Phase.IDLE;
        this.ticksRemaining = 0;
        this.resendRequired = false;
        return needed;
    }

    public void clear()
    {
        this.phase = Phase.IDLE;
        this.ticksRemaining = 0;
        this.targetYaw = 0.0F;
        this.targetPitch = 0.0F;
        this.initialCameraYaw = 0.0F;
        this.initialCameraPitch = 0.0F;
        this.joinGeneration = Long.MIN_VALUE;
        this.spoofPacketSent = false;
        this.resendRequired = false;
    }
}
