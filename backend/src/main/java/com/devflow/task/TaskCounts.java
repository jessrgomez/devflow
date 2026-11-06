package com.devflow.task;

/** Per project: all tasks, open tasks, all bugs and open bugs (bugs are tasks of type bug). */
public record TaskCounts(String projectId, Long total, Long open, Long bugs, Long openBugs) {

    /** The counts without bugs, for someone who can't see the project's Issues & Bugs. */
    public TaskCounts withoutBugs() {
        return new TaskCounts(projectId, total - bugs, open - openBugs, 0L, 0L);
    }
}
