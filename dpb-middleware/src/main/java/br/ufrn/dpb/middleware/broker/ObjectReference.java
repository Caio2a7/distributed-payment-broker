package br.ufrn.dpb.middleware.broker;

import br.ufrn.dpb.middleware.protocol.RemotingException;

import java.util.Map;
import java.util.stream.Collectors;

// Absolute Object Reference: onde o objeto mora, em cada protocolo que o no atende
public record ObjectReference(String host, Map<String, Integer> ports, String objectId) {
    public int port(String protocol) {
        Integer port = ports.get(protocol);
        if (port == null) {
            throw new RemotingException(RemotingException.Kind.UNAVAILABLE, "Node " + host + " does not serve " + protocol);
        }
        return port;
    }

    @Override
    public String toString() {
        return ports.entrySet().stream().sorted(Map.Entry.comparingByKey())
            .map(e -> e.getKey() + "://" + host + ":" + e.getValue() + "/" + objectId)
            .collect(Collectors.joining(" "));
    }
}
