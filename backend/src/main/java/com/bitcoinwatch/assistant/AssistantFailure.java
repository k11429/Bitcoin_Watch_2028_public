package com.bitcoinwatch.assistant;

/** Deliberately excludes external response bodies, prompts and secrets. */
public final class AssistantFailure extends RuntimeException {
    final int status;
    final String code;
    AssistantFailure(int status, String code, String message) { super(message); this.status = status; this.code = code; }
}
