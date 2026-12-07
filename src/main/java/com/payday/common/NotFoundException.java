package com.payday.common;

public class NotFoundException extends RuntimeException {

    public NotFoundException(String message) {
        super(message);
    }

    public static NotFoundException employee(long id) {
        return new NotFoundException("employee " + id + " not found");
    }
}
