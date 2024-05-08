package com.wilton.playground.common.exception;

/**
 * Exception thrown when something is unable to be found
 */
public class ResourceNotFoundException extends RuntimeException {
    private final String resourceName;
    private final String fieldName;
    private final Object fieldValue;

    public ResourceNotFoundException(String resourceName, String fieldName, Object fieldValue) {
        super(getErrorMessage(resourceName, fieldName, fieldValue));
        this.resourceName = resourceName;
        this.fieldName = fieldName;
        this.fieldValue = fieldValue;
    }

    public String getResourceName() {
        return resourceName;
    }

    public String getFieldName() {
        return fieldName;
    }

    public Object getFieldValue() {
        return fieldValue;
    }

    public static String getErrorMessage(String resourceName, String fieldName, Object fieldValue) {
        return String.format("%s not found with %s : '%s'", resourceName, fieldName, fieldValue);
    }
}
