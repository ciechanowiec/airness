package eu.ciechanowiec.airness.maven.node.project;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.core.StreamReadConstraints;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpResponse;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.zip.GZIPInputStream;

/**
 * The document a registry answered about one package, kept as it travelled. The whole document of a package with many
 * releases is tens of megabytes of JSON and a tenth of that compressed, and a build reads hundreds of them, so it is
 * asked for compressed and unpacked only as it is read.
 *
 * @param address    the address that answered
 * @param body       the body as it travelled
 * @param compressed whether the body is compressed with gzip
 */
record RegistryDocument(URI address, InputStream body, boolean compressed) {

    /**
     * The one content encoding a registry is asked for.
     */
    static final String GZIP = "gzip";

    /**
     * The most bytes a document may take, as it travels and unpacked alike, several times what the largest packages do.
     * A few megabytes can unpack to gigabytes, which a build would otherwise spend its memory and time on.
     */
    static final long MOST_BYTES = 256L << 20;

    private static final int OK = 200;
    private static final int UNAUTHORIZED = 401;
    private static final int FORBIDDEN = 403;
    private static final String TIME = "time";
    private static final ObjectMapper JSON = new ObjectMapper(
        JsonFactory.builder().streamReadConstraints(
            StreamReadConstraints.builder().maxDocumentLength(MOST_BYTES).build()
        ).build()
    );

    /**
     * The document an answer carries.
     *
     * @param address  the address that answered
     * @param response the answer
     * @return the document
     * @throws IllegalStateException when the answer is no success, naming the address
     */
    static RegistryDocument of(URI address, HttpResponse<byte[]> response) {
        accepted(address.toString(), response.statusCode());
        boolean compressed = response.headers().firstValue("Content-Encoding").filter(GZIP::equalsIgnoreCase)
            .isPresent();
        return new RegistryDocument(address, new ByteArrayInputStream(response.body()), compressed);
    }

    /**
     * The whole document.
     *
     * @return the document
     * @throws IllegalStateException when the body is no JSON, naming the address
     */
    JsonNode tree() {
        try (InputStream json = this.unpacked()) {
            return JSON.readTree(json);
        } catch (IOException exception) {
            throw this.unreadable(exception);
        }
    }

    /**
     * The publication times the document states, by version, read without building the rest of the document.
     *
     * @return the times as the registry writes them, none when the document states none
     * @throws IllegalStateException when the body is no JSON, naming the address
     */
    Map<String, String> publicationTimes() {
        try (JsonParser parser = JSON.createParser(this.unpacked())) {
            parser.nextToken();
            while (parser.nextToken() == JsonToken.FIELD_NAME) {
                String field = parser.currentName();
                parser.nextToken();
                if (TIME.equals(field)) {
                    return texts(parser.readValueAsTree());
                }
                parser.skipChildren();
            }
            return Map.of();
        } catch (IOException exception) {
            throw this.unreadable(exception);
        }
    }

    // A refusal names the credential the registry wants, and any other answer but a success names its status.
    private static void accepted(String address, int status) {
        if (status == OK) {
            return;
        }
        String answered = NpmRegistries.redacted(address) + " answered " + status;
        throw new IllegalStateException(
            status == UNAUTHORIZED || status == FORBIDDEN
                ? answered + ": the registry needs a credential the npm configuration does not supply for it (a"
                    + " //host/path/:_authToken line in the user's .npmrc, since a variable in a project's"
                    + " is not expanded)"
                : answered
        );
    }

    private static Map<String, String> texts(JsonNode mapping) {
        return mapping.propertyStream().filter(entry -> entry.getValue().isTextual())
            .collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, entry -> entry.getValue().textValue()));
    }

    private InputStream unpacked() throws IOException {
        return this.compressed ? new GZIPInputStream(this.body) : this.body;
    }

    private IllegalStateException unreadable(IOException exception) {
        return new IllegalStateException(
            NpmRegistries.redacted(this.address.toString()) + " answered with no JSON document that can be read",
            exception
        );
    }
}
