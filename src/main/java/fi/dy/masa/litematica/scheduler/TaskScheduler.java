package fi.dy.masa.litematica.scheduler;

import com.google.common.collect.ImmutableList;
import fi.dy.masa.litematica.scheduler.tasks.TaskBase;
import net.minecraft.client.MinecraftClient;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

public class TaskScheduler
{
    private static final TaskScheduler INSTANCE_CLIENT = new TaskScheduler();
    private static final TaskScheduler INSTANCE_SERVER = new TaskScheduler();

    private final List<TaskEntry> tasks = new ArrayList<>();
    private final List<TaskEntry> tasksToAdd = new ArrayList<>();
    private final Set<ITask> terminatingTasks = Collections.newSetFromMap(new IdentityHashMap<>());

    TaskScheduler()
    {
    }

    enum TaskLifecycleState
    {
        UNINITIALIZED,
        PENDING,
        RUNNING,
        CANCELLED,
        STOPPED
    }

    private static final class TaskEntry
    {
        final ITask task;
        TaskLifecycleState state;

        TaskEntry(ITask task)
        {
            this.task = task;
            this.state = TaskLifecycleState.UNINITIALIZED;
        }
    }

    public static TaskScheduler getInstanceClient()
    {
        return INSTANCE_CLIENT;
    }

    public static TaskScheduler getInstanceServer()
    {
        return INSTANCE_SERVER;
    }

    public static TaskScheduler getServerInstanceIfExistsOrClient()
    {
        MinecraftClient mc = MinecraftClient.getInstance();
        // Yes this is actually correct despite the naming - in single player we want to
        // schedule stuff to the integrated server's thread in some cases
        return mc.isIntegratedServerRunning() ? INSTANCE_SERVER : INSTANCE_CLIENT;
    }

    public void scheduleTask(ITask task, int interval)
    {
        if (task == null)
        {
            return;
        }

        synchronized (this)
        {
            if (this.terminatingTasks.contains(task) ||
                this.containsTaskIdentity(this.tasks, task) ||
                this.containsTaskIdentity(this.tasksToAdd, task))
            {
                return;
            }

            this.onTaskScheduled(task);
            task.createTimer(interval);
            TaskTimer timer = task.getTimer();

            if (timer != null)
            {
                timer.setNextDelay(0);
            }

            this.tasksToAdd.add(new TaskEntry(task));
        }
    }

    public void runTasks()
    {
        List<TaskEntry> newlyAdded = this.drainTasksToAdd();
        Throwable firstFailure = null;

        for (TaskEntry entry : newlyAdded)
        {
            firstFailure = appendFailure(firstFailure, this.initializeEntry(entry));
        }

        List<TaskEntry> snapshot;

        synchronized (this)
        {
            snapshot = this.tasks.isEmpty() ? Collections.emptyList() : new ArrayList<>(this.tasks);
        }

        for (TaskEntry entry : snapshot)
        {
            firstFailure = appendFailure(firstFailure, this.executeEntry(entry));
        }

        if (firstFailure != null)
        {
            rethrow(firstFailure);
        }
    }

    private List<TaskEntry> drainTasksToAdd()
    {
        synchronized (this)
        {
            if (this.tasksToAdd.isEmpty())
            {
                return Collections.emptyList();
            }

            List<TaskEntry> batch = new ArrayList<>(this.tasksToAdd.size());

            for (TaskEntry entry : this.tasksToAdd)
            {
                if (entry.state == TaskLifecycleState.UNINITIALIZED && this.containsTaskIdentity(this.tasks, entry.task) == false)
                {
                    this.tasks.add(entry);
                    batch.add(entry);
                }
            }

            this.tasksToAdd.clear();
            return batch;
        }
    }

    @Nullable
    private Throwable finishEntryRun(TaskEntry entry, boolean finished, @Nullable Throwable failure)
    {
        boolean shouldStop = false;
        boolean wasCancelled = false;

        synchronized (this)
        {
            if (entry.state == TaskLifecycleState.CANCELLED || (finished && entry.state == TaskLifecycleState.RUNNING))
            {
                wasCancelled = (entry.state == TaskLifecycleState.CANCELLED);
                this.removeEntryIdentity(this.tasks, entry);
                entry.state = TaskLifecycleState.STOPPED;
                this.terminatingTasks.add(entry.task);
                shouldStop = true;
            }
            else if (entry.state == TaskLifecycleState.RUNNING)
            {
                entry.state = TaskLifecycleState.PENDING;
            }
        }

        return shouldStop ? this.terminateTask(entry.task, wasCancelled, failure) : null;
    }

    @Nullable
    private Throwable initializeEntry(TaskEntry entry)
    {
        synchronized (this)
        {
            if (entry.state != TaskLifecycleState.UNINITIALIZED || this.containsEntryIdentity(this.tasks, entry) == false)
            {
                return null;
            }

            entry.state = TaskLifecycleState.RUNNING;
        }

        Throwable failure = null;

        try
        {
            entry.task.init();
        }
        catch (Throwable t)
        {
            failure = t;
        }

        return this.finishEntryRun(entry, failure != null, failure);
    }

    @Nullable
    private Throwable executeEntry(TaskEntry entry)
    {
        synchronized (this)
        {
            if (entry.state != TaskLifecycleState.PENDING || this.containsEntryIdentity(this.tasks, entry) == false)
            {
                return null;
            }

            entry.state = TaskLifecycleState.RUNNING;
        }

        boolean finished = false;
        Throwable failure = null;

        try
        {
            if (entry.task.shouldRemove())
            {
                finished = true;
            }
            else if (entry.task.canExecute())
            {
                TaskTimer timer = entry.task.getTimer();

                if (timer == null || timer.tick())
                {
                    finished = entry.task.execute();
                }
            }
        }
        catch (Throwable t)
        {
            finished = true;
            failure = t;
        }

        return this.finishEntryRun(entry, finished, failure);
    }

    private boolean hasMatchingLiveTask(List<TaskEntry> list, Class<? extends ITask> clazz)
    {
        for (TaskEntry entry : list)
        {
            if (this.isLive(entry) && clazz.equals(entry.task.getClass()))
            {
                return true;
            }
        }

        return false;
    }

    public boolean hasTask(Class<? extends ITask> clazz)
    {
        if (clazz == null)
        {
            return false;
        }

        synchronized (this)
        {
            return this.hasMatchingLiveTask(this.tasks, clazz) || this.hasMatchingLiveTask(this.tasksToAdd, clazz);
        }
    }

    public ImmutableList<ITask> getAllTasks()
    {
        synchronized (this)
        {
            List<ITask> liveTasks = new ArrayList<>(this.tasks.size());

            for (TaskEntry entry : this.tasks)
            {
                if (this.isLive(entry))
                {
                    liveTasks.add(entry.task);
                }
            }

            return ImmutableList.copyOf(liveTasks);
        }
    }

    private boolean isRemovableState(TaskEntry entry)
    {
        return entry.state == TaskLifecycleState.UNINITIALIZED || entry.state == TaskLifecycleState.PENDING;
    }

    private void markStopped(TaskEntry entry, List<ITask> toStop)
    {
        entry.state = TaskLifecycleState.STOPPED;
        this.terminatingTasks.add(entry.task);
        toStop.add(entry.task);
    }

    public boolean removeTask(ITask task)
    {
        if (task == null)
        {
            return false;
        }

        List<ITask> toStop = new ArrayList<>(1);
        boolean removed = false;

        synchronized (this)
        {
            for (int i = this.tasks.size() - 1; i >= 0; --i)
            {
                TaskEntry entry = this.tasks.get(i);

                if (entry.task == task)
                {
                    if (entry.state == TaskLifecycleState.RUNNING)
                    {
                        // Defer stop() until init()/execute() finishes on the owning thread.
                        entry.state = TaskLifecycleState.CANCELLED;
                        removed = true;
                    }
                    else if (this.isRemovableState(entry))
                    {
                        this.tasks.remove(i);
                        this.markStopped(entry, toStop);
                        removed = true;
                    }
                }
            }

            for (int i = this.tasksToAdd.size() - 1; i >= 0; --i)
            {
                TaskEntry entry = this.tasksToAdd.get(i);

                if (entry.task == task)
                {
                    this.tasksToAdd.remove(i);
                    removed = true;

                    if (this.isRemovableState(entry))
                    {
                        this.markStopped(entry, toStop);
                    }
                }
            }
        }

        if (toStop.isEmpty() == false)
        {
            this.stopTasksBatch(toStop, true);
        }

        return removed;
    }

    public void clearTasks()
    {
        List<ITask> toStop = new ArrayList<>();

        synchronized (this)
        {
            Iterator<TaskEntry> activeIterator = this.tasks.iterator();

            while (activeIterator.hasNext())
            {
                TaskEntry entry = activeIterator.next();

                if (entry.state == TaskLifecycleState.RUNNING)
                {
                    entry.state = TaskLifecycleState.CANCELLED;
                }
                else if (this.isRemovableState(entry))
                {
                    this.markStopped(entry, toStop);
                    activeIterator.remove();
                }
            }

            for (TaskEntry entry : this.tasksToAdd)
            {
                if (this.isRemovableState(entry))
                {
                    this.markStopped(entry, toStop);
                }
            }

            this.tasksToAdd.clear();
        }

        this.stopTasksBatch(toStop, true);
    }

    void onTaskScheduled(ITask task)
    {
        if (task instanceof TaskBase taskBase)
        {
            taskBase.clearCancelled();
        }
    }

    void onTaskCancelled(ITask task)
    {
        if (task instanceof TaskBase taskBase)
        {
            taskBase.markCancelled();
        }
    }

    private boolean isLive(TaskEntry entry)
    {
        return entry.state == TaskLifecycleState.UNINITIALIZED ||
               entry.state == TaskLifecycleState.PENDING ||
               entry.state == TaskLifecycleState.RUNNING;
    }

    private boolean containsTaskIdentity(List<TaskEntry> list, ITask task)
    {
        for (int i = 0; i < list.size(); ++i)
        {
            if (list.get(i).task == task)
            {
                return true;
            }
        }

        return false;
    }

    private boolean containsEntryIdentity(List<TaskEntry> list, TaskEntry entry)
    {
        for (int i = 0; i < list.size(); ++i)
        {
            if (list.get(i) == entry)
            {
                return true;
            }
        }

        return false;
    }

    private void removeEntryIdentity(List<TaskEntry> list, TaskEntry entry)
    {
        for (int i = list.size() - 1; i >= 0; --i)
        {
            if (list.get(i) == entry)
            {
                list.remove(i);
                return;
            }
        }
    }

    private void stopTaskSafely(ITask task)
    {
        task.stop();
    }

    @Nullable
    private Throwable terminateTask(ITask task, boolean cancelled, @Nullable Throwable primaryFailure)
    {
        Throwable result = primaryFailure;

        try
        {
            if (cancelled)
            {
                this.onTaskCancelled(task);
            }

            this.stopTaskSafely(task);
        }
        catch (Throwable stopFailure)
        {
            result = appendFailure(result, stopFailure);
        }
        finally
        {
            synchronized (this)
            {
                this.terminatingTasks.remove(task);
            }
        }

        return result;
    }

    private void stopTasksBatch(List<ITask> tasksToStop, boolean cancelled)
    {
        Throwable firstFailure = null;

        for (ITask task : tasksToStop)
        {
            firstFailure = appendFailure(firstFailure, this.terminateTask(task, cancelled, null));
        }

        if (firstFailure != null)
        {
            rethrow(firstFailure);
        }
    }

    @Nullable
    private static Throwable appendFailure(@Nullable Throwable firstFailure, @Nullable Throwable nextFailure)
    {
        if (nextFailure == null)
        {
            return firstFailure;
        }

        if (firstFailure == null)
        {
            return nextFailure;
        }

        if (firstFailure != nextFailure)
        {
            firstFailure.addSuppressed(nextFailure);
        }

        return firstFailure;
    }

    private static void rethrow(Throwable failure)
    {
        if (failure instanceof Error error)
        {
            throw error;
        }

        if (failure instanceof RuntimeException runtimeException)
        {
            throw runtimeException;
        }

        throw new RuntimeException(failure);
    }
}
