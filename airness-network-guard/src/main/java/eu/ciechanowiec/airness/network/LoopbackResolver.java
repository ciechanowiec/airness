package eu.ciechanowiec.airness.network;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.net.spi.InetAddressResolver;
import java.util.stream.Stream;

/**
 * Resolves the names that stay on the machine, and refuses every other.
 *
 * <p>A name below {@code localhost} is answered here with the loopback addresses, as RFC 6761 asks of a resolver,
 * because the runtime's own resolver asks the operating system, and many systems, Debian-based images among them,
 * send such a name to a name server that does not know it. A test that passes on one machine would then fail on
 * another. Every other name that stays on the machine goes to the runtime's own resolver.
 *
 * <p>A refused name fails as a name that does not exist fails, with an exception the caller already handles, and
 * the message says why, so a test that reached for a remote service names the rule rather than a timeout. A
 * reverse lookup is answered for a loopback address alone, because any other one would ask a name server.
 *
 * @param builtin the runtime's own resolver
 * @param local   the names that stay on the machine
 */
record LoopbackResolver(InetAddressResolver builtin, LocalNames local) implements InetAddressResolver {

    private static final String REFUSAL = "%s is not resolved, because an Airness test reaches no network beyond "
        + "the machine it runs on. Run the service it names on this machine, for example in a container the test "
        + "starts, and reach it through localhost.";

    private static final byte[] IPV4_LOOPBACK = {127, 0, 0, 1};
    private static final byte[] IPV6_LOOPBACK = {0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1};

    @Override
    public Stream<InetAddress> lookupByName(String host, LookupPolicy lookupPolicy) throws UnknownHostException {
        if (!this.local.allows(host)) {
            throw new UnknownHostException(REFUSAL.formatted(host));
        }
        return LocalNames.belowLoopback(host) ? loopback(host, lookupPolicy) : this.builtin.lookupByName(
            host, lookupPolicy
        );
    }

    // The loopback addresses of each family the policy asks for, in the order it prefers.
    private static Stream<InetAddress> loopback(String host, LookupPolicy lookupPolicy) throws UnknownHostException {
        int characteristics = lookupPolicy.characteristics();
        Stream<InetAddress> four = (characteristics & LookupPolicy.IPV4) == 0 ? Stream.empty()
            : Stream.of(InetAddress.getByAddress(host, IPV4_LOOPBACK.clone()));
        Stream<InetAddress> six = (characteristics & LookupPolicy.IPV6) == 0 ? Stream.empty()
            : Stream.of(InetAddress.getByAddress(host, IPV6_LOOPBACK.clone()));
        return (characteristics & LookupPolicy.IPV6_FIRST) == 0 ? Stream.concat(four, six) : Stream.concat(six, four);
    }

    @Override
    public String lookupByAddress(byte[] address) throws UnknownHostException {
        if (!InetAddress.getByAddress(address).isLoopbackAddress()) {
            throw new UnknownHostException(REFUSAL.formatted("The name of " + InetAddress.getByAddress(address)));
        }
        return this.builtin.lookupByAddress(address);
    }
}
