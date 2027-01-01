package fi.dy.masa.litematica.data;

import fi.dy.masa.litematica.util.ToBooleanFunction;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChatListenerDispatchTest
{
    @Test
    void singleSelfRemovingListenerDoesNotThrowConcurrentModification()
    {
        ChatListenerRegistry<String> registry = new ChatListenerRegistry<>();
        AtomicInteger calls = new AtomicInteger();
        AtomicReference<ToBooleanFunction<String>> selfRef = new AtomicReference<>();

        ToBooleanFunction<String> listener = text ->
        {
            calls.incrementAndGet();
            registry.remove(selfRef.get());
            return true;
        };
        selfRef.set(listener);

        registry.add(listener);
        assertTrue(registry.dispatch("test"));
        assertEquals(1, calls.get());
        assertFalse(registry.dispatch("second"));
        assertEquals(1, calls.get());
    }

    @Test
    void multipleListenersAllRunWhenFirstRemovesItself()
    {
        ChatListenerRegistry<String> registry = new ChatListenerRegistry<>();
        AtomicInteger secondCalls = new AtomicInteger();
        AtomicReference<ToBooleanFunction<String>> firstRef = new AtomicReference<>();

        ToBooleanFunction<String> first = text ->
        {
            registry.remove(firstRef.get());
            return false;
        };
        firstRef.set(first);

        ToBooleanFunction<String> second = text ->
        {
            secondCalls.incrementAndGet();
            return true;
        };

        registry.add(first);
        registry.add(second);
        assertTrue(registry.dispatch("test"));
        assertEquals(1, secondCalls.get());
    }
}
