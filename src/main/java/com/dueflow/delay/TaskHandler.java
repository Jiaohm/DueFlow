package com.dueflow.delay;

public interface TaskHandler {

    DelayTask.Type type();

    void handle(DelayTask task);
}
