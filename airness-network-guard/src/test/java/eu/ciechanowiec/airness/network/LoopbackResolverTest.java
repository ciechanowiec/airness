package eu.ciechanowiec.airness.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.net.spi.InetAddressResolver;
import java.net.spi.InetAddressResolver.LookupPolicy;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;

/**
 * A name below {@code localhost} resolves to the loopback addresses whatever the operating system's resolver would
 * have answered, so the verdict of a test that uses one is the same on every machine.
 */
class LoopbackResolverTest {

    /**
     * Stands for an operating system that sends a name below {@code localhost} to a name server, which does not know
     * it.
     */
    private static final InetAddressResolver NAME_SERVER = new InetAddressResolver() {

        @Override
        @SneakyThrows
        public Stream<InetAddress> lookupByName(String host, LookupPolicy lookupPolicy) {
            throw new UnknownHostException(host + ": Name or service not known");
        }

        @Override
        @SneakyThrows
        public String lookupByAddress(byte[] address) {
            throw new UnknownHostException("no name");
        }
    };

    private static final LoopbackResolver RESOLVER = new LoopbackResolver(NAME_SERVER, new LocalNames(Set.of()));
    private static final String TENANT = "Tenant-A.localhost";
    private static final String IPV4 = "IPv4";
    private static final String IPV6 = "IPv6";

    @SneakyThrows
    // The family of each loopback address the resolver answers, which leaves out any address that is not loopback.
    private static List<String> resolved(String host, int characteristics) {
        return RESOLVER.lookupByName(host, LookupPolicy.of(characteristics))
            .filter(InetAddress::isLoopbackAddress)
            .map(address -> address instanceof Inet6Address ? IPV6 : IPV4)
            .toList();
    }

    @Test
    void answersANameBelowLocalhostWithBothLoopbackAddresses() {
        assertEquals(List.of(IPV4, IPV6), resolved(TENANT, LookupPolicy.IPV4 | LookupPolicy.IPV6));
        assertEquals(
            List.of(IPV4, IPV6),
            resolved(TENANT, LookupPolicy.IPV4 | LookupPolicy.IPV6 | LookupPolicy.IPV4_FIRST)
        );
    }

    @Test
    void ordersTheLoopbackAddressesAsThePolicyPrefers() {
        assertEquals(
            List.of(IPV6, IPV4),
            resolved(TENANT, LookupPolicy.IPV4 | LookupPolicy.IPV6 | LookupPolicy.IPV6_FIRST)
        );
    }

    @Test
    void answersOnlyTheFamilyThePolicyAsksFor() {
        assertEquals(List.of(IPV4), resolved(TENANT, LookupPolicy.IPV4));
        assertEquals(List.of(IPV6), resolved(TENANT, LookupPolicy.IPV6));
    }

    @Test
    @SneakyThrows
    void namesTheAnswerAfterTheNameAsked() {
        assertEquals(
            List.of(TENANT, TENANT),
            RESOLVER.lookupByName(TENANT, LookupPolicy.of(LookupPolicy.IPV4 | LookupPolicy.IPV6))
                .map(InetAddress::getHostName).toList()
        );
    }

    @Test
    void asksTheRuntimesResolverForEveryOtherLocalName() {
        UnknownHostException unknown = assertThrows(
            UnknownHostException.class, () -> resolved("localhost", LookupPolicy.IPV4)
        );
        assertEquals("localhost: Name or service not known", unknown.getMessage());
    }
}
