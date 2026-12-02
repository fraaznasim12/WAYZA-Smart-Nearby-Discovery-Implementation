package com.accessmap.exception;

/**
 * Thrown when AI Assistant endpoints are invoked while AI is disabled or
 * unconfigured in the active environment (e.g. production without a live LLM key).
 */
public class AiServiceUnavailableException extends RuntimeException {
    public AiServiceUnavailableException(String message) {
        super(message);
    }
}
