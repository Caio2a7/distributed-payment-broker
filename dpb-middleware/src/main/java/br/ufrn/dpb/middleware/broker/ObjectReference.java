package br.ufrn.dpb.middleware.broker;

/** Absolute Object Reference: endpoint do no que hospeda o objeto + Object Id. */
public record ObjectReference(String endpoint, String objectId) {
    @Override
    public String toString() {
        return "dpb://" + endpoint + "/" + objectId;
    }
}
