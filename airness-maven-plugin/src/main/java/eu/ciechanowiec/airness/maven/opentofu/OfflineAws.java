package eu.ciechanowiec.airness.maven.opentofu;

import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;

/**
 * The real AWS provider in the test that plans a root module whole, set up so that it asks nothing of AWS.
 *
 * <p>A mocked provider answers every value AWS makes at once, such as an empty list for the tokens of a mail domain.
 * The
 * plan of a new account doesn't know those values, and OpenTofu refuses a {@code for_each} over them, so only the real
 * provider finds the defect.
 */
@UtilityClass
final class OfflineAws {

    private static final String PROVIDER = "provider";
    private static final String MOCK = "mock_provider";
    private static final String NAME = "aws";
    private static final String ALIAS = "alias";
    private static final String LOCK = ".terraform.lock.hcl";
    private static final String ADDRESS = "/hashicorp/aws";
    private static final String NONE = "none";
    private static final String TRUE = "true";
    private static final Map<String, String> SETTINGS = Map.of(
        "access_key", NONE, "secret_key", NONE, "skip_credentials_validation", TRUE, "skip_metadata_api_check", TRUE,
        "skip_requesting_account_id", TRUE
    );
    // Without a limit on its attempts the provider asks for a missing answer again for minutes.
    private static final Set<String> FREE = Set.of("region", ALIAS, "max_retries");

    /**
     * The AWS providers a root module needs, which its lock file names whether it uses them itself or its modules do.
     *
     * @param module         the directory of the root module
     * @param configurations its configuration files
     * @return the alias of each, an empty text for the one without an alias, none when the root uses no AWS
     */
    static Set<String> needed(Path module, Collection<Path> configurations) {
        boolean used = Block.read(module.resolve(LOCK)).all(PROVIDER).flatMap(block -> block.labels().stream())
            .anyMatch(address -> address.endsWith(ADDRESS));
        Set<String> configured = configurations.stream().map(Block::read).flatMap(file -> named(file, PROVIDER))
            .map(block -> block.literal(ALIAS)).collect(Collectors.toUnmodifiableSet());
        Set<String> needed = configured.isEmpty() ? Set.of("") : configured;
        return used ? needed : Set.of();
    }

    /**
     * Whether a test file plans with them.
     *
     * @param test   the whole test file
     * @param needed the alias of each provider the root needs
     * @return whether it mocks no AWS provider and declares each needed one, every one of them with the settings that
     *         keep it from a real account
     */
    static boolean planned(Block test, Set<String> needed) {
        List<Block> declared = named(test, PROVIDER).toList();
        Set<String> aliases = declared.stream().map(block -> block.literal(ALIAS)).collect(Collectors.toSet());
        boolean real = named(test, MOCK).findAny().isEmpty() && declared.stream().allMatch(OfflineAws::offline)
            && aliases.containsAll(needed);
        return needed.isEmpty() || real;
    }

    private static boolean offline(Block provider) {
        return provider.names().allMatch(
            name -> FREE.contains(name) || Objects.equals(SETTINGS.get(name), provider.literal(name))
        ) && provider.arguments().keySet().containsAll(SETTINGS.keySet());
    }

    private static Stream<Block> named(Block file, String type) {
        return file.all(type).filter(block -> block.labels().contains(NAME));
    }
}
