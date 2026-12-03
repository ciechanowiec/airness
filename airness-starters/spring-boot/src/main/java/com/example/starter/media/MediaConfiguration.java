package com.example.starter.media;

import java.net.URI;
import java.time.Duration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.checksums.RequestChecksumCalculation;
import software.amazon.awssdk.core.checksums.ResponseChecksumValidation;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3ClientBuilder;

/**
 * The client of the object store, which is told its region outright rather than left to look for it.
 *
 * <p>Where the settings give an endpoint, the store is an S3-compatible one such as RustFS, addressed by path
 * rather than by a host name per bucket, which is how such a store serves its buckets. Where they give none,
 * the store is S3 itself, addressed the way S3 addresses a bucket. Where the settings give a key pair, the
 * requests are signed with it. Where they give none, they are signed with the credentials the SDK finds the
 * way it always looks, which in Amazon Web Services are the credentials of the role the running task holds.
 * Checksums are sent only where a request needs one, which every such store accepts.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties({StorageSettings.class, ImagingSettings.class})
final class MediaConfiguration {

    private static final Duration CONNECTING = Duration.ofSeconds(5);

    private static final Duration READING = Duration.ofSeconds(60);

    @Bean(destroyMethod = "close")
    S3Client objectStore(StorageSettings settings) {
        S3ClientBuilder client = S3Client.builder()
            .region(Region.of(settings.region()))
            .credentialsProvider(credentials(settings.credentials()))
            .requestChecksumCalculation(RequestChecksumCalculation.WHEN_REQUIRED)
            .responseChecksumValidation(ResponseChecksumValidation.WHEN_REQUIRED)
            .httpClientBuilder(UrlConnectionHttpClient.builder().connectionTimeout(CONNECTING).socketTimeout(READING));
        if (!settings.endpoint().isBlank()) {
            client.endpointOverride(URI.create(settings.endpoint())).forcePathStyle(true);
        }
        return client.build();
    }

    private static AwsCredentialsProvider credentials(StorageSettings.StorageCredentials pair) {
        if (pair.given()) {
            return StaticCredentialsProvider.create(AwsBasicCredentials.create(pair.accessKey(), pair.secretKey()));
        }
        return DefaultCredentialsProvider.builder().build();
    }
}
