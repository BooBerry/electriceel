package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import org.junit.Test;

import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class DeviceIdTest {
    /**
     * RFC 9562's own example (appendix A.4)
     */
    @Test
    public void version5IsTheStandards() {
        UUID dns = UUID.fromString("6ba7b810-9dad-11d1-80b4-00c04fd430c8");

        assertEquals("2ed6657d-e927-568b-95e1-2665a8aea6a2", DeviceId.createVersion5(dns, "www.example.com").toString());
    }

    /**
     * As Python's uuid5(UUID("00000000-0000-0000-9f3c-5a7e1b2d4860"), "org.cygnusx1.electriceel") makes it: a change would make every
     * device a new one
     */
    @Test
    public void androidsIdIsTheNamespace() {
        assertEquals("92fb4eca-1cb7-57f3-a351-8180d5261f7d", DeviceId.fromAndroidId("9f3c5a7e1b2d4860").toString());
        assertEquals("82089e02-99a2-5c5a-9236-9c67e2edcda5", DeviceId.fromAndroidId("9f3c5a7e1b2d4861").toString());
    }

    @Test
    public void leadingZerosLeftOutAreTheSameId() {
        assertEquals("fe76b982-2fc0-5c58-ae7d-e11631c02166", DeviceId.fromAndroidId("0f3c5a7e1b2d4860").toString());
        assertEquals("fe76b982-2fc0-5c58-ae7d-e11631c02166", DeviceId.fromAndroidId("f3c5a7e1b2d4860").toString());
    }

    @Test
    public void noIdOfAndroidGivesNone() {
        for (String androidId : new String[] {null, "", "0000000000000000", "unknown", "-1", "9f3c5a7e1b2d48600"}) {
            assertNull(androidId, DeviceId.fromAndroidId(androidId));
        }
    }
}
