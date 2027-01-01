package fi.dy.masa.litematica.scheduler;

import com.google.common.collect.ImmutableList;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TaskSchedulerConcurrencyTest
{
    private static class BaseStubTask implements ITask
    {
        private final String name;
        private TaskTimer timer = new TaskTimer(1);
        final AtomicInteger initCount = new AtomicInteger();
        final AtomicInteger executeCount = new AtomicInteger();
        final AtomicInteger stopCount = new AtomicInteger();

        BaseStubTask(String name)
        {
            this.name = name;
        }

        @Override
        public String getDisplayName()
        {
            return this.name;
        }

        @Override
        public void init()
        {
            this.initCount.incrementAndGet();
        }

        @Override
        public boolean canExecute()
        {
            return true;
        }

        @Override
        public boolean execute()
        {
            this.executeCount.incrementAndGet();
            return false;
        }

        @Override
        public boolean shouldRemove()
        {
            return false;
        }

        @Override
        public void stop()
        {
            this.stopCount.incrementAndGet();
        }

        @Override
        public TaskTimer getTimer()
        {
            return this.timer;
        }

        @Override
        public void createTimer(int interval)
        {
            this.timer = new TaskTimer(interval);
        }
    }

    private static class EqualByNameTask extends BaseStubTask
    {
        EqualByNameTask(String name)
        {
            super(name);
        }

        @Override
        public int hashCode()
        {
            return this.getDisplayName().hashCode();
        }

        @Override
        public boolean equals(Object obj)
        {
            return obj instanceof EqualByNameTask other && this.getDisplayName().equals(other.getDisplayName());
        }
    }

    @Test
    void duplicateScheduleIgnoredWithoutMutatingTimer()
    {
        TaskScheduler scheduler = new TaskScheduler();
        BaseStubTask task = new BaseStubTask("dup");

        scheduler.scheduleTask(task, 5);
        scheduler.scheduleTask(task, 99);
        scheduler.runTasks();

        assertEquals(1, task.initCount.get());
        assertEquals(1, task.executeCount.get());

        // Scheduling again while active must be ignored and keep the existing interval (5, not 99).
        scheduler.scheduleTask(task, 99);
        for (int i = 0; i < 4; ++i)
        {
            scheduler.runTasks();
        }
        assertEquals(1, task.executeCount.get());

        scheduler.runTasks();
        assertEquals(2, task.executeCount.get());
        assertEquals(0, task.stopCount.get());
    }

    @Test
    void equalButDistinctInstancesRemovedByIdentityOnly()
    {
        TaskScheduler scheduler = new TaskScheduler();
        EqualByNameTask first = new EqualByNameTask("same");
        EqualByNameTask second = new EqualByNameTask("same");

        scheduler.scheduleTask(first, 1);
        scheduler.scheduleTask(second, 1);
        scheduler.runTasks();

        assertEquals(2, scheduler.getAllTasks().size());
        assertTrue(scheduler.removeTask(first));
        assertFalse(scheduler.removeTask(first));

        assertEquals(1, first.stopCount.get());
        assertEquals(0, second.stopCount.get());

        ImmutableList<ITask> remaining = scheduler.getAllTasks();
        assertEquals(1, remaining.size());
        assertSame(second, remaining.get(0));
    }

    @Test
    void reentrantRemoveInsideStopDoesNotDoubleStopOrRemoveNewerEqualTask()
    {
        TaskScheduler scheduler = new TaskScheduler();
        AtomicBoolean reentrantRemoveResult = new AtomicBoolean(true);

        EqualByNameTask[] holder = new EqualByNameTask[1];
        EqualByNameTask first = new EqualByNameTask("same")
        {
            @Override
            public void stop()
            {
                super.stop();
                reentrantRemoveResult.set(scheduler.removeTask(this));
            }
        };
        holder[0] = first;
        EqualByNameTask second = new EqualByNameTask("same");

        scheduler.scheduleTask(first, 1);
        scheduler.scheduleTask(second, 1);
        scheduler.runTasks();

        assertTrue(scheduler.removeTask(holder[0]));
        assertFalse(reentrantRemoveResult.get());
        assertEquals(1, first.stopCount.get());
        assertEquals(0, second.stopCount.get());
        assertEquals(1, scheduler.getAllTasks().size());
        assertSame(second, scheduler.getAllTasks().get(0));
    }

    @Test
    void deferredCancelDuringExecuteStopsExactlyOnceAfterExecuteReturns() throws Exception
    {
        TaskScheduler scheduler = new TaskScheduler();
        CountDownLatch enteredExecute = new CountDownLatch(1);
        CountDownLatch allowExecuteExit = new CountDownLatch(1);
        AtomicBoolean stopCalledWhileExecuting = new AtomicBoolean(false);
        AtomicBoolean executing = new AtomicBoolean(false);

        BaseStubTask task = new BaseStubTask("long")
        {
            @Override
            public boolean execute()
            {
                executing.set(true);
                enteredExecute.countDown();
                try
                {
                    if (allowExecuteExit.await(5, SECONDS) == false)
                    {
                        throw new AssertionError("Timed out waiting to exit execute()");
                    }
                }
                catch (InterruptedException e)
                {
                    Thread.currentThread().interrupt();
                }
                finally
                {
                    executing.set(false);
                }

                return super.execute();
            }

            @Override
            public void stop()
            {
                if (executing.get())
                {
                    stopCalledWhileExecuting.set(true);
                }

                super.stop();
            }
        };

        scheduler.scheduleTask(task, 1);

        ExecutorService pool = Executors.newSingleThreadExecutor();
        try
        {
            Future<?> runFuture = pool.submit(scheduler::runTasks);
            assertTrue(enteredExecute.await(5, SECONDS));

            assertTrue(scheduler.removeTask(task));
            // Duplicate removal while CANCELLED must return false.
            assertFalse(scheduler.removeTask(task));
            assertEquals(0, task.stopCount.get(), "stop() must wait until execute() finishes");
            assertTrue(scheduler.getAllTasks().isEmpty());
            assertFalse(scheduler.hasTask(task.getClass()));

            allowExecuteExit.countDown();
            runFuture.get(5, SECONDS);

            assertFalse(stopCalledWhileExecuting.get());
            assertEquals(1, task.stopCount.get());
            assertTrue(scheduler.getAllTasks().isEmpty());
        }
        finally
        {
            pool.shutdownNow();
        }
    }

    @Test
    void deferredCancelDuringInitStopsExactlyOnceAfterInitReturns() throws Exception
    {
        TaskScheduler scheduler = new TaskScheduler();
        CountDownLatch enteredInit = new CountDownLatch(1);
        CountDownLatch allowInitExit = new CountDownLatch(1);
        AtomicBoolean initializing = new AtomicBoolean(false);
        AtomicBoolean stopCalledWhileInitializing = new AtomicBoolean(false);

        BaseStubTask task = new BaseStubTask("init-cancel")
        {
            @Override
            public void init()
            {
                initializing.set(true);
                enteredInit.countDown();
                try
                {
                    if (allowInitExit.await(5, SECONDS) == false)
                    {
                        throw new AssertionError("Timed out waiting to exit init()");
                    }
                }
                catch (InterruptedException e)
                {
                    Thread.currentThread().interrupt();
                }
                finally
                {
                    initializing.set(false);
                }

                super.init();
            }

            @Override
            public void stop()
            {
                if (initializing.get())
                {
                    stopCalledWhileInitializing.set(true);
                }

                super.stop();
            }
        };

        scheduler.scheduleTask(task, 1);

        ExecutorService pool = Executors.newSingleThreadExecutor();
        try
        {
            Future<?> runFuture = pool.submit(scheduler::runTasks);
            assertTrue(enteredInit.await(5, SECONDS));

            assertTrue(scheduler.removeTask(task));
            assertEquals(0, task.stopCount.get());

            allowInitExit.countDown();
            runFuture.get(5, SECONDS);

            assertFalse(stopCalledWhileInitializing.get());
            assertEquals(0, task.executeCount.get());
            assertEquals(1, task.stopCount.get());
        }
        finally
        {
            pool.shutdownNow();
        }
    }

    @Test
    void clearTasksStopsActiveAndQueuedAndDefersRunning() throws Exception
    {
        TaskScheduler scheduler = new TaskScheduler();
        CountDownLatch enteredExecute = new CountDownLatch(1);
        CountDownLatch allowExecuteExit = new CountDownLatch(1);
        AtomicBoolean runningActive = new AtomicBoolean(false);
        AtomicBoolean stopOverlap = new AtomicBoolean(false);

        BaseStubTask runningTask = new BaseStubTask("running")
        {
            @Override
            public boolean execute()
            {
                runningActive.set(true);
                enteredExecute.countDown();
                try
                {
                    allowExecuteExit.await(5, SECONDS);
                }
                catch (InterruptedException e)
                {
                    Thread.currentThread().interrupt();
                }
                finally
                {
                    runningActive.set(false);
                }

                return super.execute();
            }

            @Override
            public void stop()
            {
                if (runningActive.get())
                {
                    stopOverlap.set(true);
                }

                super.stop();
            }
        };

        BaseStubTask activeIdleTask = new BaseStubTask("idle-active");
        BaseStubTask queuedTask = new BaseStubTask("queued");

        scheduler.scheduleTask(runningTask, 1);
        scheduler.scheduleTask(activeIdleTask, 10);

        // Execute once on runner thread so activeIdleTask is active and pending; runningTask blocks inside execute().
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try
        {
            Future<?> runFuture = pool.submit(scheduler::runTasks);
            assertTrue(enteredExecute.await(5, SECONDS));

            scheduler.scheduleTask(queuedTask, 1);
            scheduler.clearTasks();

            // Active idle and queued tasks stop immediately; runningTask waits until execute() exits.
            assertEquals(1, activeIdleTask.stopCount.get());
            assertEquals(1, queuedTask.stopCount.get());
            assertEquals(0, runningTask.stopCount.get());

            allowExecuteExit.countDown();
            runFuture.get(5, SECONDS);

            assertFalse(stopOverlap.get());
            assertEquals(1, runningTask.stopCount.get());
            assertEquals(1, activeIdleTask.stopCount.get());
            assertEquals(1, queuedTask.stopCount.get());
            assertTrue(scheduler.getAllTasks().isEmpty());
        }
        finally
        {
            pool.shutdownNow();
        }
    }

    @Test
    void reentrantSelfRemoveInsideExecuteStopsExactlyOnce()
    {
        TaskScheduler scheduler = new TaskScheduler();
        BaseStubTask selfRemoving = new BaseStubTask("self")
        {
            @Override
            public boolean execute()
            {
                super.execute();
                assertTrue(scheduler.removeTask(this));
                assertEquals(0, this.stopCount.get());
                return true;
            }
        };

        scheduler.scheduleTask(selfRemoving, 1);
        scheduler.runTasks();

        assertEquals(1, selfRemoving.executeCount.get());
        assertEquals(1, selfRemoving.stopCount.get());
        assertTrue(scheduler.getAllTasks().isEmpty());
    }

    @Test
    void tasksToAddDrainedAsBatchBeforeExecutionAndChildRunsNextTick()
    {
        TaskScheduler scheduler = new TaskScheduler();
        List<String> events = new ArrayList<>();
        BaseStubTask child = new BaseStubTask("child")
        {
            @Override
            public void init()
            {
                events.add("child.init");
                super.init();
            }

            @Override
            public boolean execute()
            {
                events.add("child.exec");
                super.execute();
                return true;
            }
        };

        BaseStubTask first = new BaseStubTask("first")
        {
            @Override
            public void init()
            {
                events.add("first.init");
                super.init();
            }

            @Override
            public boolean execute()
            {
                events.add("first.exec");
                scheduler.scheduleTask(child, 1);
                super.execute();
                return true;
            }
        };

        BaseStubTask second = new BaseStubTask("second")
        {
            @Override
            public void init()
            {
                events.add("second.init");
                super.init();
            }

            @Override
            public boolean execute()
            {
                events.add("second.exec");
                super.execute();
                return true;
            }
        };

        scheduler.scheduleTask(first, 1);
        scheduler.scheduleTask(second, 1);
        scheduler.runTasks();

        assertEquals(List.of("first.init", "second.init", "first.exec", "second.exec"), events);

        scheduler.runTasks();
        assertEquals(List.of("first.init", "second.init", "first.exec", "second.exec", "child.init", "child.exec"), events);
    }

    @Test
    void stopBatchContinuesStoppingAllTasksWhenOneThrows()
    {
        TaskScheduler scheduler = new TaskScheduler();
        BaseStubTask throwing = new BaseStubTask("boom")
        {
            @Override
            public void stop()
            {
                super.stop();
                throw new IllegalStateException("boom");
            }
        };
        BaseStubTask healthy = new BaseStubTask("ok");

        scheduler.scheduleTask(throwing, 1);
        scheduler.scheduleTask(healthy, 1);

        assertThrows(IllegalStateException.class, scheduler::clearTasks);
        assertEquals(1, throwing.stopCount.get());
        assertEquals(1, healthy.stopCount.get());
        assertTrue(scheduler.getAllTasks().isEmpty());
    }

    @Test
    void initThrowingStopsFailingTaskAndStillInitializesAndRunsRemainingBatch()
    {
        TaskScheduler scheduler = new TaskScheduler();
        BaseStubTask failing = new BaseStubTask("init-boom")
        {
            @Override
            public void init()
            {
                super.init();
                throw new IllegalStateException("init boom");
            }
        };
        BaseStubTask healthy = new BaseStubTask("healthy")
        {
            @Override
            public boolean execute()
            {
                super.execute();
                return true;
            }
        };

        scheduler.scheduleTask(failing, 1);
        scheduler.scheduleTask(healthy, 1);

        assertThrows(IllegalStateException.class, scheduler::runTasks);
        assertEquals(1, failing.initCount.get());
        assertEquals(0, failing.executeCount.get());
        assertEquals(1, failing.stopCount.get());
        assertEquals(1, healthy.initCount.get());
        assertEquals(1, healthy.executeCount.get());
        assertEquals(1, healthy.stopCount.get());
        assertTrue(scheduler.getAllTasks().isEmpty());
    }

    @Test
    void cancellingPendingTaskInSameBatchWhileEarlierTaskBlocksInInitSkipsInit() throws Exception
    {
        TaskScheduler scheduler = new TaskScheduler();
        CountDownLatch enteredInit = new CountDownLatch(1);
        CountDownLatch allowInitExit = new CountDownLatch(1);

        BaseStubTask blocker = new BaseStubTask("blocker")
        {
            @Override
            public void init()
            {
                enteredInit.countDown();
                try
                {
                    if (allowInitExit.await(5, SECONDS) == false)
                    {
                        throw new AssertionError("Timed out waiting to exit init()");
                    }
                }
                catch (InterruptedException e)
                {
                    Thread.currentThread().interrupt();
                }

                super.init();
            }
        };
        BaseStubTask queuedInBatch = new BaseStubTask("queued-in-batch");

        scheduler.scheduleTask(blocker, 1);
        scheduler.scheduleTask(queuedInBatch, 1);

        ExecutorService pool = Executors.newSingleThreadExecutor();
        try
        {
            Future<?> runFuture = pool.submit(scheduler::runTasks);
            assertTrue(enteredInit.await(5, SECONDS));

            assertTrue(scheduler.removeTask(queuedInBatch));
            assertEquals(0, queuedInBatch.initCount.get(), "Cancelled UNINITIALIZED task must never call init()");
            assertEquals(1, queuedInBatch.stopCount.get());

            allowInitExit.countDown();
            runFuture.get(5, SECONDS);

            assertEquals(0, queuedInBatch.initCount.get());
            assertEquals(0, queuedInBatch.executeCount.get());
            assertEquals(1, queuedInBatch.stopCount.get());
            assertEquals(1, blocker.initCount.get());
            assertEquals(1, blocker.executeCount.get());
        }
        finally
        {
            pool.shutdownNow();
        }
    }

    @Test
    void executeThrowingStopsTaskExactlyOnceAndPropagatesSuppressedStopFailure()
    {
        TaskScheduler scheduler = new TaskScheduler();
        BaseStubTask failing = new BaseStubTask("exec-boom")
        {
            @Override
            public boolean execute()
            {
                super.execute();
                throw new IllegalStateException("exec boom");
            }

            @Override
            public void stop()
            {
                super.stop();
                throw new IllegalArgumentException("stop boom");
            }
        };

        scheduler.scheduleTask(failing, 1);

        IllegalStateException thrown = assertThrows(IllegalStateException.class, scheduler::runTasks);
        assertEquals(1, failing.stopCount.get());
        assertEquals(1, thrown.getSuppressed().length);
        assertTrue(thrown.getSuppressed()[0] instanceof IllegalArgumentException);
        assertTrue(scheduler.getAllTasks().isEmpty());
    }

    @Test
    void cancellingRunningTaskBeforeItReturnsFinishedMarksCancelledBeforeStopAndAbortsOnly() throws Exception
    {
        List<String> events = Collections.synchronizedList(new ArrayList<>());
        AtomicBoolean cancelledFlag = new AtomicBoolean(false);
        AtomicInteger completedCount = new AtomicInteger();
        AtomicInteger abortedCount = new AtomicInteger();

        TaskScheduler scheduler = new TaskScheduler()
        {
            @Override
            void onTaskCancelled(ITask task)
            {
                events.add("markCancelled");
                cancelledFlag.set(true);
            }
        };

        CountDownLatch enteredExecute = new CountDownLatch(1);
        CountDownLatch allowExecuteExit = new CountDownLatch(1);

        BaseStubTask task = new BaseStubTask("save-task")
        {
            volatile boolean finished;

            @Override
            public boolean execute()
            {
                enteredExecute.countDown();
                try
                {
                    if (allowExecuteExit.await(5, SECONDS) == false)
                    {
                        throw new AssertionError("Timed out waiting to exit execute()");
                    }
                }
                catch (InterruptedException e)
                {
                    Thread.currentThread().interrupt();
                }

                this.finished = true;
                return true;
            }

            @Override
            public void stop()
            {
                events.add("stop");
                super.stop();

                if (this.finished && cancelledFlag.get() == false)
                {
                    completedCount.incrementAndGet();
                }
                else
                {
                    abortedCount.incrementAndGet();
                }
            }
        };

        scheduler.scheduleTask(task, 1);

        ExecutorService pool = Executors.newSingleThreadExecutor();
        try
        {
            Future<?> runFuture = pool.submit(scheduler::runTasks);
            assertTrue(enteredExecute.await(5, SECONDS));

            assertTrue(scheduler.removeTask(task));
            assertEquals(0, task.stopCount.get());

            allowExecuteExit.countDown();
            runFuture.get(5, SECONDS);

            assertEquals(List.of("markCancelled", "stop"), events);
            assertEquals(0, completedCount.get());
            assertEquals(1, abortedCount.get());
            assertEquals(1, task.stopCount.get());
        }
        finally
        {
            pool.shutdownNow();
        }
    }

    @Test
    void reschedulingSameTaskWhileStopIsBlockedIsRejectedWithoutOverlap() throws Exception
    {
        TaskScheduler scheduler = new TaskScheduler();
        CountDownLatch enteredStop = new CountDownLatch(1);
        CountDownLatch allowStopExit = new CountDownLatch(1);
        AtomicBoolean stopping = new AtomicBoolean(false);
        AtomicBoolean overlapDetected = new AtomicBoolean(false);

        BaseStubTask task = new BaseStubTask("terminating")
        {
            @Override
            public void init()
            {
                if (stopping.get())
                {
                    overlapDetected.set(true);
                }

                super.init();
            }

            @Override
            public boolean execute()
            {
                if (stopping.get())
                {
                    overlapDetected.set(true);
                }

                super.execute();
                return true;
            }

            @Override
            public void stop()
            {
                stopping.set(true);
                enteredStop.countDown();
                try
                {
                    if (allowStopExit.await(5, SECONDS) == false)
                    {
                        throw new AssertionError("Timed out waiting to exit stop()");
                    }
                }
                catch (InterruptedException e)
                {
                    Thread.currentThread().interrupt();
                }
                finally
                {
                    stopping.set(false);
                }

                super.stop();
            }
        };

        scheduler.scheduleTask(task, 1);

        ExecutorService pool = Executors.newSingleThreadExecutor();
        try
        {
            Future<?> runFuture = pool.submit(scheduler::runTasks);
            assertTrue(enteredStop.await(5, SECONDS));

            // Attempt to reschedule the exact same instance while stop() is still running.
            scheduler.scheduleTask(task, 1);
            assertFalse(scheduler.hasTask(task.getClass()));
            assertTrue(scheduler.getAllTasks().isEmpty());

            allowStopExit.countDown();
            runFuture.get(5, SECONDS);

            assertFalse(overlapDetected.get());
            assertEquals(1, task.initCount.get());
            assertEquals(1, task.executeCount.get());
            assertEquals(1, task.stopCount.get());
            assertTrue(scheduler.getAllTasks().isEmpty());

            // Once stop() has fully exited, rescheduling the instance works again cleanly.
            scheduler.scheduleTask(task, 1);
            assertTrue(scheduler.hasTask(task.getClass()));
        }
        finally
        {
            pool.shutdownNow();
        }
    }

    @Test
    void rescheduleAfterCancelClearsCancellationAndNotifiesCompletionOnce()
    {
        AtomicBoolean cancelledFlag = new AtomicBoolean(false);
        AtomicInteger completedCount = new AtomicInteger();
        AtomicInteger abortedCount = new AtomicInteger();
        AtomicInteger clearCalls = new AtomicInteger();

        TaskScheduler scheduler = new TaskScheduler()
        {
            @Override
            void onTaskScheduled(ITask task)
            {
                clearCalls.incrementAndGet();
                cancelledFlag.set(false);
            }

            @Override
            void onTaskCancelled(ITask task)
            {
                cancelledFlag.set(true);
            }
        };

        AtomicBoolean shouldFinish = new AtomicBoolean(false);
        BaseStubTask task = new BaseStubTask("reused")
        {
            volatile boolean finished;

            @Override
            public boolean execute()
            {
                super.execute();

                if (shouldFinish.get())
                {
                    this.finished = true;
                    return true;
                }

                return false;
            }

            @Override
            public void stop()
            {
                super.stop();

                if (this.finished && cancelledFlag.get() == false)
                {
                    completedCount.incrementAndGet();
                }
                else
                {
                    abortedCount.incrementAndGet();
                }
            }
        };

        // First lifecycle: schedule and cancel.
        scheduler.scheduleTask(task, 1);
        assertEquals(1, clearCalls.get());
        assertTrue(scheduler.removeTask(task));
        assertTrue(cancelledFlag.get());
        assertEquals(1, abortedCount.get());
        assertEquals(0, completedCount.get());

        // Second lifecycle: reschedule same task instance, let it finish naturally.
        abortedCount.set(0);
        shouldFinish.set(true);
        scheduler.scheduleTask(task, 1);
        assertEquals(2, clearCalls.get());
        assertFalse(cancelledFlag.get());

        scheduler.runTasks();
        assertEquals(1, completedCount.get());
        assertEquals(0, abortedCount.get());
        assertEquals(2, task.stopCount.get());
        assertTrue(scheduler.getAllTasks().isEmpty());
    }

    @Test
    void concurrentStressHasZeroDoubleStopsAndZeroExecuteStopOverlap() throws Exception
    {
        TaskScheduler scheduler = new TaskScheduler();
        int workerThreads = 4;
        int tasksPerProducer = 150;
        AtomicInteger overlapViolations = new AtomicInteger();
        List<BaseStubTask> allTasks = new CopyOnWriteArrayList<>();
        List<Throwable> errors = Collections.synchronizedList(new ArrayList<>());

        CyclicBarrier startBarrier = new CyclicBarrier(workerThreads + 2);
        CountDownLatch producersDone = new CountDownLatch(2);
        AtomicBoolean stopRunners = new AtomicBoolean(false);

        ExecutorService pool = Executors.newFixedThreadPool(workerThreads + 2);
        try
        {
            for (int p = 0; p < 2; ++p)
            {
                final int producerId = p;
                pool.submit(() ->
                {
                    try
                    {
                        startBarrier.await(5, SECONDS);

                        for (int i = 0; i < tasksPerProducer; ++i)
                        {
                            AtomicBoolean inExecute = new AtomicBoolean(false);
                            BaseStubTask task = new BaseStubTask("p" + producerId + "-" + i)
                            {
                                @Override
                                public boolean execute()
                                {
                                    inExecute.set(true);
                                    try
                                    {
                                        Thread.yield();
                                        return super.execute() || this.executeCount.get() >= 2;
                                    }
                                    finally
                                    {
                                        inExecute.set(false);
                                    }
                                }

                                @Override
                                public void stop()
                                {
                                    if (inExecute.get())
                                    {
                                        overlapViolations.incrementAndGet();
                                    }

                                    super.stop();
                                }
                            };

                            allTasks.add(task);
                            scheduler.scheduleTask(task, 1);

                            if (i % 5 == 0)
                            {
                                scheduler.removeTask(task);
                            }
                        }
                    }
                    catch (Throwable t)
                    {
                        errors.add(t);
                    }
                    finally
                    {
                        producersDone.countDown();
                    }
                });
            }

            // Two concurrent runner threads calling runTasks()
            for (int r = 0; r < 2; ++r)
            {
                pool.submit(() ->
                {
                    try
                    {
                        startBarrier.await(5, SECONDS);

                        while (stopRunners.get() == false)
                        {
                            scheduler.runTasks();
                            Thread.yield();
                        }
                    }
                    catch (Throwable t)
                    {
                        errors.add(t);
                    }
                });
            }

            // Remover thread calling removeTask and periodic clearTasks
            pool.submit(() ->
            {
                try
                {
                    startBarrier.await(5, SECONDS);

                    while (stopRunners.get() == false)
                    {
                        ImmutableList<ITask> snap = scheduler.getAllTasks();
                        if (snap.isEmpty() == false)
                        {
                            scheduler.removeTask(snap.get(0));
                        }
                        if (allTasks.size() % 40 == 0)
                        {
                            scheduler.clearTasks();
                        }
                        Thread.yield();
                    }
                }
                catch (Throwable t)
                {
                    errors.add(t);
                }
            });

            // Main coordinator releases the barrier
            startBarrier.await(5, SECONDS);
            assertTrue(producersDone.await(15, SECONDS));
            stopRunners.set(true);

            pool.shutdown();
            assertTrue(pool.awaitTermination(10, TimeUnit.SECONDS));

            // Drain anything remaining
            scheduler.clearTasks();

            assertTrue(errors.isEmpty(), "Unexpected errors during stress test: " + errors);
            assertEquals(0, overlapViolations.get(), "stop() overlapped with execute()");
            assertEquals(workerThreads / 2 * tasksPerProducer, allTasks.size());
            assertTrue(scheduler.getAllTasks().isEmpty());

            for (BaseStubTask task : allTasks)
            {
                assertEquals(1, task.stopCount.get(), "Task " + task.getDisplayName() + " stopped " + task.stopCount.get() + " times");
            }
        }
        finally
        {
            pool.shutdownNow();
        }
    }
}
