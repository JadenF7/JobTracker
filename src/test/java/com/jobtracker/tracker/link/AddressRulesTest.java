package com.jobtracker.tracker.link;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.net.InetAddress;
import java.net.UnknownHostException;

import static org.assertj.core.api.Assertions.assertThat;

class AddressRulesTest {

    @ParameterizedTest(name = "{1}: {0}")
    @CsvSource(delimiter = '|', value = {
            "0.0.0.0           | this network 0.0.0.0/8",
            "0.1.2.3           | this network 0.0.0.0/8",
            "10.0.0.1          | private 10.0.0.0/8",
            "10.255.255.255    | private 10.0.0.0/8",
            "100.64.0.1        | carrier NAT 100.64.0.0/10",
            "100.100.100.200   | carrier NAT 100.64.0.0/10 (Alibaba Cloud metadata)",
            "127.0.0.1         | loopback 127.0.0.0/8",
            "127.10.20.30      | loopback 127.0.0.0/8",
            "169.254.169.254   | link-local 169.254.0.0/16 (AWS, GCP and Azure metadata)",
            "172.16.0.1        | private 172.16.0.0/12",
            "172.31.255.255    | private 172.16.0.0/12",
            "192.0.0.1         | IETF protocol assignments 192.0.0.0/24",
            "192.168.1.1       | private 192.168.0.0/16",
            "198.18.0.1        | benchmarking 198.18.0.0/15",
            "224.0.0.1         | multicast 224.0.0.0/4",
            "240.0.0.1         | reserved 240.0.0.0/4",
            "255.255.255.255   | broadcast",
            "::                | IPv6 unspecified",
            "::1               | IPv6 loopback",
            "fe80::1           | IPv6 link-local fe80::/10",
            "fc00::1           | IPv6 unique local fc00::/7",
            "fd00:ec2::254     | IPv6 unique local fc00::/7 (AWS metadata)",
            "ff02::1           | IPv6 multicast",
            "::ffff:10.0.0.1   | IPv4-mapped private address",
            "::ffff:127.0.0.1  | IPv4-mapped loopback",
            "::127.0.0.1       | IPv4-compatible loopback",
            "2002:a00:1::      | 6to4 wrapping 10.0.0.1",
            "64:ff9b::a9fe:a9fe| NAT64 wrapping 169.254.169.254",
    })
    void blocksAddressesThatAreNotPublic(String address, String range) throws UnknownHostException {
        assertThat(AddressRules.isPublic(InetAddress.getByName(address.strip()))).as(range).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"8.8.8.8", "1.1.1.1", "104.18.0.1", "172.32.0.1", "100.128.0.1", "198.20.0.1",
            "2606:4700::1111", "2a00:1450:4001::200e", "::ffff:8.8.8.8", "2002:808:808::"})
    void allowsPublicAddresses(String address) throws UnknownHostException {
        assertThat(AddressRules.isPublic(InetAddress.getByName(address))).isTrue();
    }
}
