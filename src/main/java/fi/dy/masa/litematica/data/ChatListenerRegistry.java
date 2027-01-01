package fi.dy.masa.litematica.data;

import fi.dy.masa.litematica.util.ToBooleanFunction;

import java.util.ArrayList;
import java.util.List;

/**
 * Thread-safe, snapshot-iterated chat listener registry.
 * Listeners may safely add or remove themselves (or others) during dispatch.
 */
final class ChatListenerRegistry<T>
{
    private final List<ToBooleanFunction<T>> listeners = new ArrayList<>();

    void add(ToBooleanFunction<T> listener)
    {
        if (listener == null)
        {
            return;
        }

        synchronized (this.listeners)
        {
            this.listeners.add(listener);
        }
    }

    void remove(ToBooleanFunction<T> listener)
    {
        synchronized (this.listeners)
        {
            this.listeners.remove(listener);
        }
    }

    void clear()
    {
        synchronized (this.listeners)
        {
            this.listeners.clear();
        }
    }

    boolean dispatch(T message)
    {
        List<ToBooleanFunction<T>> snapshot;

        synchronized (this.listeners)
        {
            if (this.listeners.isEmpty())
            {
                return false;
            }

            snapshot = new ArrayList<>(this.listeners);
        }

        boolean cancel = false;

        for (ToBooleanFunction<T> listener : snapshot)
        {
            cancel |= listener.applyAsBoolean(message);
        }

        return cancel;
    }
}
