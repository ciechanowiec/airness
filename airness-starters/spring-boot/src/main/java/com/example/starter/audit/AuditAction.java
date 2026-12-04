package com.example.starter.audit;

/**
 * What was done that the audit trail records: every outcome of a sign-in and every sign-out, every account
 * the identity provider created or restated and every session it refused to renew, every change an
 * administrator makes to a task somebody else keeps, and every test email an administrator sends themselves.
 */
public enum AuditAction {

    /**
     * Somebody tried to sign in.
     */
    SIGN_IN,

    /**
     * Somebody signed out.
     */
    SIGN_OUT,

    /**
     * The identity provider refused to renew a session, which ended it.
     */
    SESSION_ENDED,

    /**
     * An account was written: at the first sign-in of somebody the provider describes, or by the
     * demonstration.
     */
    ACCOUNT_CREATED,

    /**
     * A sign-in brought the name, the address or the subject of an account up to what the provider says.
     */
    ACCOUNT_RESTATED,

    /**
     * A sign-in brought the role of an account up to what the provider grants, which is recorded beside the
     * restatement, so a change of what an account may do is never read as a change of its name.
     */
    ROLE_CHANGED,

    /**
     * An administrator changed what a task somebody else keeps says.
     */
    TASK_REVISED,

    /**
     * An administrator moved a task somebody else keeps to another status.
     */
    TASK_MOVED,

    /**
     * An administrator removed a task somebody else keeps.
     */
    TASK_REMOVED,

    /**
     * An administrator attached a file to a task somebody else keeps.
     */
    ATTACHMENT_ADDED,

    /**
     * An administrator took a file from a task somebody else keeps.
     */
    ATTACHMENT_REMOVED,

    /**
     * An administrator had the application send a test email to their own address, which proves whether it
     * can deliver one.
     */
    TEST_EMAIL
}
