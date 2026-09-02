package com.cuzz.rookiearcheology.storage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.*;

final class RookieStorageTest {
    @TempDir Path temp;
    private RookieStorage open() { return new RookieStorage(temp.resolve("test.db")); }
    private RookieStorage.ActionRecord action(String event, String artifact) {
        return new RookieStorage.ActionRecord(event, "player-a", "elitefantasy:fish_clean_1", "assemble", artifact);
    }
    @Test void completionEventsAreIdempotentAndUnlockOnlyExplicitArtifacts() {
        try (var db = open()) {
            assertTrue(db.recordAction(action("first", null)));
            assertFalse(db.recordAction(action("first", null)));
            assertEquals(1, db.progress("player-a").getFirst().count());
            assertTrue(db.unlocks("player-a").isEmpty());
            assertTrue(db.recordAction(action("second", "fish")));
            assertEquals(Set.of("fish"), db.unlocks("player-a"));
        }
    }
    @Test void rewardsRequireEligibilityAndHaveStableOneTimeClaims() {
        try (var db = open()) {
            assertThrows(IllegalStateException.class, () -> db.reserveReward("player-a", "first_fish", Set.of("fish"), "Fish", new byte[]{1}));
            assertTrue(db.deliveries("player-a").isEmpty());
            db.recordAction(action("first", "fish"));
            String id = db.reserveReward("player-a", "first_fish", Set.of("fish"), "Fish", new byte[]{1,2});
            assertThrows(IllegalStateException.class, () -> db.reserveReward("player-a", "first_fish", Set.of("fish"), "Fish", new byte[]{1}));
            assertFalse(db.startDelivery(id, "other-player"));
            assertTrue(db.startDelivery(id, "player-a"));
            assertFalse(db.startDelivery(id, "player-a"));
            db.finishDelivery(id);
            assertTrue(db.deliveries("player-a").isEmpty());
        }
        try (var db = open()) { assertEquals(Set.of("first_fish"), db.claimedRewards("player-a")); }
    }
    @Test void donationReservationAndCommitAreUniqueAcrossRestarts() {
        try (var db = open()) {
            String tx = db.prepareDonation("public", "fish", "player-a", "A", new byte[]{7});
            assertThrows(IllegalStateException.class, () -> db.prepareDonation("public", "fish", "player-b", "B", new byte[]{8}));
            db.commitDonation(tx);
        }
        try (var db = open()) {
            db.recoverUncertain();
            assertEquals("COMMITTED", db.donation("public", "fish").status());
            assertEquals("player-a", db.donation("public", "fish").player());
            assertThrows(IllegalStateException.class, () -> db.prepareDonation("public", "fish", "player-b", "B", new byte[]{8}));
        }
    }
    @Test void interruptedCrossInventoryOperationsFreezeInsteadOfReplaying() {
        try (var db = open()) {
            db.openEscrow("session", "player-a", new byte[]{1});
            String delivery = db.createDelivery("player-a", "pending", new byte[]{2});
            db.startDelivery(delivery, "player-a");
            db.prepareDonation("public", "fish", "player-a", "A", new byte[]{3});
        }
        try (var db = open()) {
            assertEquals(4, db.recoverUncertain());
            assertEquals("REVIEW", db.deliveries("player-a").getFirst().status());
            assertEquals("REVIEW", db.donation("public", "fish").status());
            assertEquals(3, db.reviews().size());
            assertThrows(IllegalStateException.class, () -> db.escrowContents("session"));
            assertEquals(0, db.recoverUncertain());
        }
    }
    @Test void normalCloseReturnsExactEscrowOnce() {
        try (var db = open()) {
            db.openEscrow("session", "player-a", new byte[]{1,2});
            db.saveEscrow("session", new byte[]{3,4});
            db.closeEscrow("session", "player-a", "refund", false);
            assertArrayEquals(new byte[]{3,4}, db.deliveries("player-a").getFirst().contents());
            assertThrows(IllegalStateException.class, () -> db.closeEscrow("session", "player-a", "refund", false));
            assertEquals(1, db.deliveries("player-a").size());
        }
        try (var db = open()) {
            assertEquals(0, db.recoverUncertain());
            assertEquals("PENDING", db.deliveries("player-a").getFirst().status());
        }
    }
    @Test void craftingEscrowOutputAndProgressCommitTogether() {
        try (var db = open()) {
            assertThrows(IllegalStateException.class, () -> db.craft("missing", "player-a", "fish", new byte[]{2}, new byte[]{3}, action("bad","fish")));
            assertTrue(db.deliveries("player-a").isEmpty());
            assertTrue(db.unlocks("player-a").isEmpty());
            db.openEscrow("session", "player-a", new byte[]{1});
            db.craft("session", "player-a", "fish", new byte[]{2}, new byte[]{3}, action("good","fish"));
            assertArrayEquals(new byte[]{2}, db.escrowContents("session"));
            assertArrayEquals(new byte[]{3}, db.deliveries("player-a").getFirst().contents());
            assertEquals(Set.of("fish"), db.unlocks("player-a"));
        }
    }
    @Test void registrationUpsertsAndDeletesOnlyExactKindAndId() {
        try (var db = open()) {
            db.putRecord("site", "one", "old");
            db.putRecord("station", "one", "keep");
            db.putRecord("site", "one", "new");
            assertEquals("new", db.records("site").get("one"));
            db.deleteRecord("site", "one");
            assertTrue(db.records("site").isEmpty());
            assertEquals("keep", db.records("station").get("one"));
        }
    }
    @Test void escrowCannotBeCraftedOrRefundedToAnotherPlayer() {
        try (var db = open()) {
            db.openEscrow("private", "player-a", new byte[]{42});
            assertThrows(IllegalStateException.class, () -> db.closeEscrow("private", "player-b", "wrong", false));
            assertThrows(IllegalStateException.class, () -> db.craft("private", "player-b", "wrong", new byte[]{1}, new byte[]{2}, null));
            assertArrayEquals(new byte[]{42}, db.escrowContents("private"));
            assertTrue(db.deliveries("player-b").isEmpty());
        }
    }
    @Test void finalFurnitureOperationHasDurableIntentAndExactlyOnceReference() {
        try (var db = open()) {
            String cancelled = db.prepareExcavation("anchor-uuid", "player-a", new byte[]{1});
            db.cancelExcavation(cancelled);
            String committed = db.prepareExcavation("anchor-uuid", "player-a", new byte[]{2});
            db.commitExcavation(committed, java.util.List.of(action("excavate-final", "fish")));
            assertEquals(Set.of("fish"), db.unlocks("player-a"));
            assertThrows(IllegalStateException.class, () -> db.commitExcavation(committed, java.util.List.of(action("duplicate", "fish"))));
            assertThrows(IllegalStateException.class, () -> db.prepareExcavation("anchor-uuid", "player-a", new byte[]{2}));
            db.prepareExcavation("interrupted-anchor", "player-a", new byte[]{3});
        }
        try (var db = open()) {
            assertEquals(1, db.recoverUncertain());
            assertTrue(db.reviews().getFirst().contains("interrupted-anchor"));
            assertThrows(IllegalStateException.class, () -> db.prepareExcavation("interrupted-anchor", "player-a", new byte[]{3}));
            assertEquals(1, db.progress("player-a").getFirst().count());
        }
    }
    @Test void lockedDatabaseCannotPartiallyReserveRewardOrConsumeEscrow() throws Exception {
        try (var db = open(); var blocker = java.sql.DriverManager.getConnection("jdbc:sqlite:" + temp.resolve("test.db"))) {
            db.recordAction(action("eligible", "fish"));
            db.openEscrow("session", "player-a", new byte[]{42});
            blocker.setAutoCommit(false);
            try (var statement = blocker.createStatement()) { statement.executeUpdate("INSERT INTO records VALUES('lock','writer','held')"); }
            assertThrows(RookieStorage.StorageException.class, () -> db.reserveReward("player-a", "first_fish", Set.of("fish"), "reward", new byte[]{1}));
            assertThrows(RookieStorage.StorageException.class, () -> db.craft("session", "player-a", "clean", new byte[]{2}, new byte[]{3}, null));
            assertThrows(RookieStorage.StorageException.class, () -> db.prepareExcavation("anchor", "player-a", new byte[]{4}));
            blocker.rollback();
            assertTrue(db.claimedRewards("player-a").isEmpty());
            assertTrue(db.deliveries("player-a").isEmpty());
            assertArrayEquals(new byte[]{42}, db.escrowContents("session"));
        }
    }
}
