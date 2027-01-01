package fi.dy.masa.litematica.util;

public enum PrinterItemRequestResult
{
    AVAILABLE_IN_HAND,
    PENDING_TRANSFER,
    REQUESTED_PICK,
    MISSING_OR_COOLDOWN,
    BLOCKED_UNSAFE_SLOT
}
