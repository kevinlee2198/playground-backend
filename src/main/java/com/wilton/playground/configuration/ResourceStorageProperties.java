package com.wilton.playground.configuration;

import java.time.Duration;
import org.springframework.util.unit.DataSize;

public class ResourceStorageProperties {
    private final S3 s3 = new S3();
    private final VideoUpload videoUpload = new VideoUpload();

    public S3 getS3() {
        return s3;
    }

    public VideoUpload getVideoUpload() {
        return videoUpload;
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

    public static class VideoUpload {
        private DataSize maxSize;
        private DataSize maxSizePerDay;
        private DataSize partSize;
        private Duration addressLifetime;
        private Duration unfinishedLifetime;

        public DataSize getMaxSize() {
            return maxSize;
        }

        public void setMaxSize(DataSize maxSize) {
            this.maxSize = maxSize;
        }

        public DataSize getMaxSizePerDay() {
            return maxSizePerDay;
        }

        public void setMaxSizePerDay(DataSize maxSizePerDay) {
            this.maxSizePerDay = maxSizePerDay;
        }

        public DataSize getPartSize() {
            return partSize;
        }

        public void setPartSize(DataSize partSize) {
            this.partSize = partSize;
        }

        public Duration getAddressLifetime() {
            return addressLifetime;
        }

        public void setAddressLifetime(Duration addressLifetime) {
            this.addressLifetime = addressLifetime;
        }

        public Duration getUnfinishedLifetime() {
            return unfinishedLifetime;
        }

        public void setUnfinishedLifetime(Duration unfinishedLifetime) {
            this.unfinishedLifetime = unfinishedLifetime;
        }
    }
}
