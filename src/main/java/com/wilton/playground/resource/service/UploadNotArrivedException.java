package com.wilton.playground.resource.service;

public class UploadNotArrivedException extends RuntimeException {

    public UploadNotArrivedException() {
        super("The file has not been uploaded yet.");
    }
}
