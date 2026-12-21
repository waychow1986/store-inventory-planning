package com.storeplanning.invplan.config;

public record HostPort(String host, int port) {
    public static HostPort parse(String address, int defaultPort) {
        String a = address == null ? "" : address.trim();
        if (a.startsWith("http://")) {
            a = a.substring(7);
        } else if (a.startsWith("https://")) {
            a = a.substring(8);
        }
        int slash = a.indexOf('/');
        if (slash >= 0) {
            a = a.substring(0, slash);
        }
        int idx = a.lastIndexOf(':');
        if (idx > 0 && a.indexOf(':') == idx) {
            return new HostPort(a.substring(0, idx), Integer.parseInt(a.substring(idx + 1)));
        }
        return new HostPort(a, defaultPort);
    }

    @Override
    public String toString() {
        return host + ":" + port;
    }
}
