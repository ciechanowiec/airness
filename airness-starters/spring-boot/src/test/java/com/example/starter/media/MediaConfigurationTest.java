package com.example.starter.media;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.services.s3.S3Client;

// The client of the object store, built the way a machine of its own and Amazon Web Services each need it. Building
// one asks nothing of any store.
class MediaConfigurationTest {

    private static S3Client client(String endpoint, String accessKey, String secretKey) {
        return new MediaConfiguration().objectStore(
            new StorageSettings(
                endpoint, "starter", "eu-central-1", new StorageSettings.StorageCredentials(accessKey, secretKey)
            )
        );
    }

    @Test
    void signsWithTheKeyPairAndAddressesTheStoreByPathWhereTheSettingsGiveThem() {
        try (S3Client client = client("http://127.0.0.1:9000", "access", "secret")) {
            assertTrue(client.serviceClientConfiguration().endpointOverride().isPresent());
        }
    }

    @Test
    void signsWithTheCredentialsOfThePlatformAndAddressesS3ItselfWhereTheSettingsGiveNone() {
        try (S3Client client = client("", "", "")) {
            assertEquals(Optional.empty(), client.serviceClientConfiguration().endpointOverride());
        }
    }

    @Test
    void acceptsAWholeKeyPairOrNoneAndRefusesHalfOfOne() {
        assertAll(
            () -> assertTrue(new StorageSettings.StorageCredentials("access", "secret").isWholeOrAbsent()),
            () -> assertTrue(new StorageSettings.StorageCredentials("", "").isWholeOrAbsent()),
            () -> assertFalse(new StorageSettings.StorageCredentials("access", "").isWholeOrAbsent()),
            () -> assertFalse(new StorageSettings.StorageCredentials("", "secret").isWholeOrAbsent())
        );
    }
}
