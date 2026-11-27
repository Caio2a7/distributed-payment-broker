package br.ufrn.dpb.middleware.broker;

public record ObjectReference(String endpoint, String objectId) {
    @Override
    public String toString() {
        return "dpb://" + endpoint + "/" + objectId;
    }
}
