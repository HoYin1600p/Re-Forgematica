package fi.dy.masa.litematica.util;

import fi.dy.masa.litematica.Litematica;
import fi.dy.masa.litematica.util.QuarkRotationMapping.MappedLockProfile;
import net.minecraft.block.BlockState;
import net.minecraft.block.StairsBlock;
import net.minecraft.client.MinecraftClient;
import net.minecraft.state.property.Properties;
import net.minecraft.state.property.Property;
import net.minecraft.util.math.Direction;
import net.minecraftforge.fml.ModList;

import javax.annotation.Nullable;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

public class QuarkRotationCompat
{
    private static final String MOD_ID = "quark";
    private static final int SECOND_CLEAR_DELAY_TICKS = 2;
    static final int MAX_CLEAR_RETRIES = 3;

    @Nullable private static Constructor<?> lockProfileConstructor;
    @Nullable private static Constructor<?> setLockProfileMessageConstructor;
    @Nullable private static Method sendToServerMethod;
    @Nullable private static Property<?> verticalSlabTypeProperty;
    private static boolean initialized;
    private static boolean initializationFailed;
    private static boolean sendFailureLogged;
    private static final ClearRetryState CLEAR_RETRY_STATE = new ClearRetryState();
    private static long lastServerJoinGeneration = -1L;

    public static boolean applyLockForState(BlockState state, MinecraftClient mc)
    {
        syncSessionGeneration();

        if (state == null || isSessionActive(mc) == false || init() == false)
        {
            return false;
        }

        @Nullable LockProfile profile = getLockProfileForState(state);

        return profile != null && sendProfile(profile);
    }

    public static void clearLockWithRetry()
    {
        syncSessionGeneration();
        MinecraftClient mc = MinecraftClient.getInstance();

        if (isSessionActive(mc) == false || init() == false)
        {
            resetSessionState();
            return;
        }

        boolean sent = sendProfile(null);
        CLEAR_RETRY_STATE.scheduleAfterImmediateSend(
                sent, NetworkServerStorageScope.getServerJoinGeneration(), SECOND_CLEAR_DELAY_TICKS, MAX_CLEAR_RETRIES);
    }

    public static void tick(MinecraftClient mc)
    {
        syncSessionGeneration();

        if (CLEAR_RETRY_STATE.isPending() == false)
        {
            return;
        }

        if (isSessionActive(mc) == false ||
            CLEAR_RETRY_STATE.getJoinGeneration() != NetworkServerStorageScope.getServerJoinGeneration())
        {
            resetSessionState();
            return;
        }

        if (CLEAR_RETRY_STATE.onTickShouldSend())
        {
            boolean sent = sendProfile(null);
            CLEAR_RETRY_STATE.onSendResult(sent, SECOND_CLEAR_DELAY_TICKS);
        }
    }

    public static void resetSessionState()
    {
        CLEAR_RETRY_STATE.reset();
        sendFailureLogged = false;
        lastServerJoinGeneration = NetworkServerStorageScope.getServerJoinGeneration();
    }

    private static void syncSessionGeneration()
    {
        long current = NetworkServerStorageScope.getServerJoinGeneration();

        if (lastServerJoinGeneration != current)
        {
            CLEAR_RETRY_STATE.reset();
            sendFailureLogged = false;
            lastServerJoinGeneration = current;
        }
    }

    private static boolean isSessionActive(@Nullable MinecraftClient mc)
    {
        return mc != null && mc.player != null && mc.world != null && mc.isInSingleplayer() == false;
    }

    private static boolean init()
    {
        if (initialized)
        {
            return initializationFailed == false;
        }

        initialized = true;
        ModList modList = ModList.get();

        if (modList == null || modList.isLoaded(MOD_ID) == false)
        {
            initializationFailed = true;
            return false;
        }

        try
        {
            Class<?> lockProfileClass = Class.forName("vazkii.quark.content.tweaks.module.LockRotationModule$LockProfile");
            Class<?> setLockProfileMessageClass = Class.forName("vazkii.quark.base.network.message.SetLockProfileMessage");
            Class<?> quarkNetworkClass = Class.forName("vazkii.quark.base.network.QuarkNetwork");

            lockProfileConstructor = lockProfileClass.getConstructor(Direction.class, int.class);
            setLockProfileMessageConstructor = setLockProfileMessageClass.getConstructor(lockProfileClass);
            sendToServerMethod = findSendToServerMethod(quarkNetworkClass);
            verticalSlabTypeProperty = findVerticalSlabTypeProperty();
            initializationFailed = sendToServerMethod == null;
        }
        catch (Exception e)
        {
            initializationFailed = true;
        }

        return initializationFailed == false;
    }

    @Nullable
    private static Method findSendToServerMethod(Class<?> quarkNetworkClass)
    {
        for (Method method : quarkNetworkClass.getMethods())
        {
            if (method.getName().equals("sendToServer") && method.getParameterCount() == 1)
            {
                return method;
            }
        }

        return null;
    }

    @Nullable
    private static Property<?> findVerticalSlabTypeProperty()
    {
        try
        {
            Class<?> verticalSlabBlockClass = Class.forName("vazkii.quark.content.building.block.VerticalSlabBlock");
            Field field = verticalSlabBlockClass.getField("TYPE");
            Object value = field.get(null);

            if (value instanceof Property<?> property)
            {
                return property;
            }
        }
        catch (Exception ignore)
        {
            return null;
        }

        return null;
    }

    private static boolean sendProfile(@Nullable LockProfile profile)
    {
        if (init() == false || lockProfileConstructor == null || setLockProfileMessageConstructor == null || sendToServerMethod == null)
        {
            return false;
        }

        try
        {
            Object quarkProfile = profile != null ? lockProfileConstructor.newInstance(profile.facing, profile.half) : null;
            Object message = setLockProfileMessageConstructor.newInstance(new Object[] { quarkProfile });
            sendToServerMethod.invoke(null, message);
            sendFailureLogged = false;
            return true;
        }
        catch (Exception e)
        {
            if (sendFailureLogged == false)
            {
                sendFailureLogged = true;
                Litematica.logger.warn("Transient failure sending Quark lock rotation packet", e);
            }
        }

        return false;
    }

    @Nullable
    private static LockProfile getLockProfileForState(BlockState state)
    {
        String rawDirectionName = null;
        boolean isStairs = false;
        boolean isHopper = false;

        if (state.contains(Properties.FACING))
        {
            rawDirectionName = state.get(Properties.FACING).asString();
        }
        else if (state.contains(Properties.HOPPER_FACING))
        {
            rawDirectionName = state.get(Properties.HOPPER_FACING).asString();
            isHopper = true;
        }
        else
        {
            @Nullable String verticalSlabDirection = getVerticalSlabDirectionName(state);

            if (verticalSlabDirection != null)
            {
                rawDirectionName = verticalSlabDirection;
            }
            else if (state.contains(Properties.HORIZONTAL_FACING))
            {
                rawDirectionName = state.get(Properties.HORIZONTAL_FACING).asString();
                isStairs = state.getBlock() instanceof StairsBlock;
            }
            else if (state.contains(Properties.AXIS))
            {
                rawDirectionName = QuarkRotationMapping.mapAxisToDirection(state.get(Properties.AXIS).asString());
            }
        }

        int half = getQuarkHalf(state);
        @Nullable MappedLockProfile mapped = QuarkRotationMapping.mapLockProfile(rawDirectionName, half, isStairs, isHopper);

        if (mapped == null)
        {
            return null;
        }

        @Nullable Direction profileDirection = getDirectionByName(mapped.getProfileFacing());
        return profileDirection != null ? new LockProfile(profileDirection, mapped.getHalf()) : null;
    }

    @Nullable
    private static String getVerticalSlabDirectionName(BlockState state)
    {
        if (verticalSlabTypeProperty != null && state.contains(verticalSlabTypeProperty))
        {
            Object value = state.get(verticalSlabTypeProperty);
            return value != null ? QuarkRotationMapping.normalizeDirectionName(value.toString()) : null;
        }

        return null;
    }

    @Nullable
    private static Direction getDirectionByName(@Nullable String name)
    {
        String normalized = QuarkRotationMapping.normalizeDirectionName(name);

        if (normalized == null)
        {
            return null;
        }

        return switch (normalized)
        {
            case "down" -> Direction.DOWN;
            case "up" -> Direction.UP;
            case "north" -> Direction.NORTH;
            case "south" -> Direction.SOUTH;
            case "west" -> Direction.WEST;
            case "east" -> Direction.EAST;
            default -> null;
        };
    }

    private static int getQuarkHalf(BlockState state)
    {
        if (state.contains(Properties.SLAB_TYPE))
        {
            return QuarkRotationMapping.mapSlabTypeToHalf(state.get(Properties.SLAB_TYPE).asString());
        }

        if (state.contains(Properties.BLOCK_HALF))
        {
            return QuarkRotationMapping.mapBlockHalfToHalf(state.get(Properties.BLOCK_HALF).asString());
        }

        return QuarkRotationMapping.HALF_NONE;
    }

    static final class ClearRetryState
    {
        private int delayedTicks = -1;
        private int retriesRemaining;
        private long joinGeneration = -1L;
        private boolean confirmationOnly;

        void scheduleAfterImmediateSend(boolean immediateSent, long currentJoinGeneration, int delayTicks, int maxRetries)
        {
            this.delayedTicks = delayTicks;
            this.joinGeneration = currentJoinGeneration;
            this.confirmationOnly = immediateSent;
            this.retriesRemaining = immediateSent ? 0 : Math.max(0, maxRetries);
        }

        boolean isPending()
        {
            return this.delayedTicks >= 0;
        }

        long getJoinGeneration()
        {
            return this.joinGeneration;
        }

        void reset()
        {
            this.delayedTicks = -1;
            this.retriesRemaining = 0;
            this.joinGeneration = -1L;
            this.confirmationOnly = false;
        }

        /**
         * Advances the countdown by one tick. Returns true when a clear packet should be attempted
         * now, consuming one retry slot before sending when not a post-success confirmation clear.
         */
        boolean onTickShouldSend()
        {
            if (this.delayedTicks < 0 || --this.delayedTicks > 0)
            {
                return false;
            }

            if (this.confirmationOnly)
            {
                return true;
            }

            if (this.retriesRemaining <= 0)
            {
                this.reset();
                return false;
            }

            --this.retriesRemaining;
            return true;
        }

        void onSendResult(boolean sent, int retryDelayTicks)
        {
            if (sent || this.confirmationOnly || this.retriesRemaining <= 0)
            {
                this.reset();
            }
            else
            {
                this.delayedTicks = retryDelayTicks;
            }
        }
    }

    private static class LockProfile
    {
        private final Direction facing;
        private final int half;

        private LockProfile(Direction facing, int half)
        {
            this.facing = facing;
            this.half = half;
        }
    }
}
