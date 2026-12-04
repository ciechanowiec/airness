package eu.ciechanowiec.airness.governance.container;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Verifies how environment variable names are read from each kind of file.
 */
class EnvironmentRulesTest {

    @Test
    void readsOnlyTheInterpolationsThatSupplyNoValueOfTheirOwn() {
        String compose = """
            services:
              db:
                environment:
                  PASSWORD: ${DB_PASSWORD}
                  PORT: ${DB_PORT:-5432}
                  USER: ${DB_USER-admin}
                  NAME: ${DB_NAME:?set the database name}
                  HOST: $DB_HOST
                  ESCAPED: $${LITERAL_ONLY_IN_SHELL}
                  AGAIN: ${DB_PASSWORD}
            """;
        assertEquals(
            Set.of("DB_PASSWORD"), EnvironmentRules.interpolated(compose),
            "a default, a required-with-message form, the unbraced form and an escaped dollar need nothing"
        );
    }

    @Test
    void readsTheAssignmentsAnExampleFileDocuments() {
        String example = """
            # DB_COMMENTED=no
            DB_PASSWORD=
            export DB_PORT=5432
              DB_USER = admin
            """;
        assertEquals(
            Set.of("DB_PASSWORD", "DB_PORT", "DB_USER"), EnvironmentRules.documented(example),
            "an exported or indented assignment documents a name and a comment does not"
        );
    }

    @Test
    void readsEveryCredentialAnExampleFileGivesAValue() {
        String example = """
            # DB_PASSWORD=value
            DB_PASSWORD=value
            DB_PASSWD=value
            export API_KEY=value
              private_key = "value"
            SESSION_SECRET='value'
            Github_Token=value # issued per developer
            DB_USER=value
            KEYCLOAK_URL=value
            """;
        assertEquals(
            Set.of("API_KEY", "DB_PASSWD", "DB_PASSWORD", "Github_Token", "SESSION_SECRET", "private_key"),
            EnvironmentRules.valuedCredentials(example),
            "a name holding a password, a secret or a token, or ending in a key, marks a credential in any case"
        );
    }

    @Test
    void readsACredentialWordRatherThanAFragmentOfAnother() {
        String example = """
            APIKEY=value
            CLIENTSECRET=value
            DB_PASSWORD2=value
            SECRET_KEY_BASE=value
            Github_Tokens=value
            SPRING_AI_OPENAI_CHAT_OPTIONS_MAXTOKENS=4096
            SPRING_SECURITY_OAUTH2_CLIENT_PROVIDER_KEYCLOAK_TOKENURI=https://id.example.invalid/token
            GF_AUTH_GENERIC_OAUTH_TOKEN_URL=https://id.example.invalid/token
            VAULT_SECRET_URI=https://vault.example.invalid/app
            PASSWORD_MIN_LENGTH=12
            JWT_TOKEN_TTL=3600
            POSTGRES_PASSWORD_FILE=/run/secrets/postgres
            MONKEY_BUSINESS=value
            SERVER_SSL_KEY_STORE_TYPE=PKCS12
            """;
        assertEquals(
            Set.of("APIKEY", "CLIENTSECRET", "DB_PASSWORD2", "SECRET_KEY_BASE"),
            EnvironmentRules.valuedCredentials(example),
            "a credential word followed by a letter is another word, and a name ending in where or how a credential"
                + " is kept names no credential"
        );
    }

    @Test
    void leavesAnEmptyCredentialAlone() {
        String example = """
            DB_PASSWORD=
            export API_KEY=""
            SESSION_SECRET=''
            GITHUB_TOKEN= # issued per developer
            """;
        assertEquals(
            Set.of(), EnvironmentRules.valuedCredentials(example),
            "an empty assignment, quoted or followed by a comment, documents the name and supplies nothing"
        );
    }

    @Test
    void leavesASwitchAloneAndKeepsEveryOtherValueReported() {
        String example = """
            ARCHIVE_PASSWORD=true
            export MIRROR_TOKEN=FALSE
            REPORT_SECRET="False" # off by default
            UPLOAD_KEY='true'
            DB_PASSWORD=truest
            API_KEY=yes
            SESSION_SECRET="true'
            """;
        assertEquals(
            Set.of("API_KEY", "DB_PASSWORD", "SESSION_SECRET"), EnvironmentRules.valuedCredentials(example),
            "true or false in any case, bare or quoted, is a switch, and anything else is still a value"
        );
    }

    @Test
    void readsEveryWayAWorkflowSuppliesAName() {
        String workflow = """
            env:
              DB_PASSWORD: ${{ secrets.DATABASE_SECRET }}
            jobs:
              verify:
                steps:
                  - run: mvn verify
                    env:
                      TOKEN: ${{ vars.SHARED_TOKEN }}
                      lowercase: ignored
            """;
        assertEquals(
            Set.of("DATABASE_SECRET", "DB_PASSWORD", "SHARED_TOKEN", "TOKEN"), EnvironmentRules.supplied(workflow),
            "a capitalised key at any depth and a secret, variable or env reference all supply a name"
        );
    }

    @Test
    void recognisesAWorkflowThatRunsVerification() {
        assertTrue(EnvironmentRules.verifying("      - run: mvn --batch-mode verify\n"), "verify is verification");
        assertTrue(EnvironmentRules.verifying("      - run: ./mvnw install -Pextended\n"), "install includes verify");
        assertFalse(EnvironmentRules.verifying("      - run: mvn deploy:help\n      - run: echo verify\n"), "neither");
        assertFalse(EnvironmentRules.verifying("      - run: mvn clean package\n"), "package stops before verify");
        assertFalse(
            EnvironmentRules.verifying("      - run: mvn --batch-mode deploy -DskipTests\n"),
            "a run that skips the checks evaluates no compose file"
        );
        assertTrue(
            EnvironmentRules.verifying("      - run: |\n          mvn --batch-mode \\\n            clean verify\n"),
            "a command continued with a backslash is one command"
        );
        assertFalse(
            EnvironmentRules.verifying("      - run: |\n          mvn \\\n            install -Dmaven.test.skip\n"),
            "the skip is read on the continued line too"
        );
    }

    @Test
    void readsTheNamesANextBuildInlinesInBothForms() {
        String source = "process.env.NEXT_PUBLIC_A + process.env[ \"NEXT_PUBLIC_B\" ] + process.env.OTHER";
        assertEquals(
            Set.of("NEXT_PUBLIC_A", "NEXT_PUBLIC_B"),
            EnvironmentRules.inlined(source),
            "only the prefixed reads are inlined"
        );
    }

    @Test
    void readsEveryBuildArgumentWithOrWithoutADefaultAcrossContinuedLines() {
        assertEquals(
            Set.of("FIRST", "SECOND", "THIRD"),
            EnvironmentRules.buildArguments("FROM a\narg FIRST=1 \\\n  SECOND\nFROM b\nARG THIRD\nRUN ARG=x\n"),
            "every stage is read as one namespace, and an ARG word inside RUN declares nothing"
        );
    }
}
