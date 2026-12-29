package com.crm.importapi.service;

/**
 * Thrown before claiming a job when all configured worker slots are busy,
 * allowing callers (schedulers/SQS consumers) to leave the job queued without failing it.
 */
public class WorkerCapacityExhaustedException extends IllegalStateException {

    public WorkerCapacityExhaustedException(String message) {
        super(message);
    }
}
