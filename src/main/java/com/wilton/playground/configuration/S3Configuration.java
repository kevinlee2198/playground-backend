package com.wilton.playground.configuration;

import com.wilton.playground.configuration.properties.PlaygroundConfigurationProperties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

@Configuration
public class S3Configuration {

    @Bean
    @ConditionalOnProperty(name = "playground.storage.s3.bucket-name")
    public S3Client s3Client(PlaygroundConfigurationProperties configProperties) {
        ResourceStorageProperties.S3 s3 = configProperties.getStorage().getS3();
        return S3Client.builder().region(Region.of(s3.getRegion())).build();
    }

    @Bean
    @ConditionalOnProperty(name = "playground.storage.s3.bucket-name")
    public S3Presigner s3Presigner(PlaygroundConfigurationProperties configProperties) {
        ResourceStorageProperties.S3 s3 = configProperties.getStorage().getS3();
        return S3Presigner.builder().region(Region.of(s3.getRegion())).build();
    }
}
