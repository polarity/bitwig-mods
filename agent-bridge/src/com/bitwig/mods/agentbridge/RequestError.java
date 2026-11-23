package com.bitwig.mods.agentbridge;

final class RequestError extends RuntimeException {
    final String code;

    RequestError(String code, String message) {
        super(message);
        this.code = code;
    }
}
