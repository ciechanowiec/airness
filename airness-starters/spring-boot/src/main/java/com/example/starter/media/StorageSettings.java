package com.example.starter.media;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Where the bytes of every stored file live: an object store that speaks S3. On a developer's machine and in
 * the tests it is RustFS, reached at an endpoint of its own with a key pair of its own. In Amazon Web
 * Services it is S3 itself, reached without an endpoint, and the application signs its requests with the
 * credentials the platform hands the running task, so no key is stored anywhere. A start that is missing the
 * bucket or the region fails rather than writing files somewhere else.
 *
 * @param endpoint    the address of an S3-compatible store, or empty for S3 itself
 * @param bucket      the bucket every file is written into
 * @param region      the region the store answers for, which an S3-compatible store accepts as given
 * @param credentials the key pair the application signs its requests with, or an empty pair for the
 *                    credentials of the platform
 */
@Validated
@ConfigurationProperties(prefix = "app.storage", ignoreUnknownFields = false)
public record StorageSettings(
    @NotNull String endpoint,
    @NotBlank String bucket,
    @NotBlank String region,
    @NotNull @Valid StorageCredentials credentials
) {

    /**
     * The key pair the application signs its requests to the object store with. Either both halves are given
     * or neither is, because one half alone signs nothing.
     *
     * @param accessKey the public half, or empty
     * @param secretKey the secret half, or empty
     */
    public record StorageCredentials(@NotNull String accessKey, @NotNull String secretKey) {

        /**
         * Answers whether the pair is given at all.
         *
         * @return whether the public half is given
         */
        public boolean given() {
            return !this.accessKey.isBlank();
        }

        /**
         * Answers whether both halves are given, or neither is.
         *
         * @return whether the pair is whole or absent
         */
        @AssertTrue(message = "Give both halves of the storage key pair, or neither")
        public boolean isWholeOrAbsent() {
            return this.accessKey.isBlank() == this.secretKey.isBlank();
        }
    }
}
