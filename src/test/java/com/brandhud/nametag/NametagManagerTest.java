package com.brandhud.nametag;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NametagManagerTest {

    @Test
    void buildsWeightOrdered16CharTeamIdsWithClamping() {
        UUID uuid = UUID.fromString("12345678-abcd-ef00-1122-334455667788");

        String ownerTeam = NametagManager.buildTeamId(uuid, 1000);
        String adminTeam = NametagManager.buildTeamId(uuid, 500);
        String defaultTeam = NametagManager.buildTeamId(uuid, 0);
        String negativeTeam = NametagManager.buildTeamId(uuid, -25);
        String hugeTeam = NametagManager.buildTeamId(uuid, 50000);

        assertEquals("bh_8999_12345678", ownerTeam);
        assertEquals("bh_9499_12345678", adminTeam);
        assertEquals("bh_9999_12345678", defaultTeam);
        assertEquals("bh_9999_12345678", negativeTeam);
        assertEquals("bh_0000_12345678", hugeTeam);

        assertEquals(16, ownerTeam.length());
        assertTrue(ownerTeam.compareTo(adminTeam) < 0);
        assertTrue(adminTeam.compareTo(defaultTeam) < 0);
    }
}
