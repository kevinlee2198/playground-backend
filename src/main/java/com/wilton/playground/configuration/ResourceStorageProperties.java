package com.wilton.playground.configuration;

import java.time.Duration;

public class ResourceStorageProperties {
    private final S3 s3 = new S3();

    public S3 getS3() {
        return s3;
    }

    public static class S3 {
        private String bucketName;
        private String region;
        private Duration presignDuration;

        public String getBucketName() {
            return bucketName;
        }

        public void setBucketName(String bucketName) {
            this.bucketName = bucketName;
        }

        public String getRegion() {
            return region;
        }

        public void setRegion(String region) {
            this.region = region;
        }

        public Duration getPresignDuration() {
            return presignDuration;
        }

        public void setPresignDuration(Duration presignDuration) {
            this.presignDuration = presignDuration;
        }
    }
}
