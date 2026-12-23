package com.ecommerce.platform.events;

/** O evento não pode ser lido. Repetir não resolve sozinho; ele termina no dead letter topic. */
public class InvalidEventException extends RuntimeException {

    public InvalidEventException(String message, Throwable cause) {
        super(message, cause);
    }
}
