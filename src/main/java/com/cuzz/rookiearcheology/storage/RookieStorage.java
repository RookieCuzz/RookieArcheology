package com.cuzz.rookiearcheology.storage;

import java.nio.file.Path;
import java.sql.*;
import java.util.*;

/** Local, bounded SQLite transactions. No Bukkit objects or world operations are used here. */
public final class RookieStorage implements AutoCloseable {
    private final Connection connection;
    public record Progress(String item, String action, int count, long firstAt) { }
    public record Donation(String museum, String artifact, String player, String name, long created, String tx, String status) { }
    public record Delivery(String id, String player, String label, byte[] contents, String status) { }
    public record ActionRecord(String event, String player, String item, String action, String artifact) { }
    public static final class StorageException extends RuntimeException {
        public StorageException(String message, Throwable cause) { super(message, cause); }
    }
    @FunctionalInterface private interface Work<T> { T run() throws SQLException; }
    @FunctionalInterface private interface Mapper<T> { T read(ResultSet row) throws SQLException; }

    public RookieStorage(Path file) {
        try {
            Class.forName("org.sqlite.JDBC");
            connection = DriverManager.getConnection("jdbc:sqlite:" + file.toAbsolutePath());
            try (Statement s = connection.createStatement()) {
                s.execute("PRAGMA journal_mode=WAL");
                s.execute("PRAGMA synchronous=FULL");
                s.execute("PRAGMA busy_timeout=100");
                s.execute("PRAGMA foreign_keys=ON");
                s.execute("CREATE TABLE IF NOT EXISTS records(kind TEXT NOT NULL,id TEXT NOT NULL,data TEXT NOT NULL,PRIMARY KEY(kind,id))");
                s.execute("CREATE TABLE IF NOT EXISTS events(event_id TEXT PRIMARY KEY,player TEXT NOT NULL,item TEXT NOT NULL,action TEXT NOT NULL,created INTEGER NOT NULL)");
                s.execute("CREATE TABLE IF NOT EXISTS progress(player TEXT NOT NULL,item TEXT NOT NULL,action TEXT NOT NULL,count INTEGER NOT NULL,first_at INTEGER NOT NULL,PRIMARY KEY(player,item,action))");
                s.execute("CREATE TABLE IF NOT EXISTS unlocks(player TEXT NOT NULL,artifact TEXT NOT NULL,created INTEGER NOT NULL,PRIMARY KEY(player,artifact))");
                s.execute("CREATE TABLE IF NOT EXISTS operations(id TEXT PRIMARY KEY,player TEXT NOT NULL,kind TEXT NOT NULL,reference TEXT NOT NULL,state TEXT NOT NULL,payload BLOB,created INTEGER NOT NULL)");
                s.execute("CREATE TABLE IF NOT EXISTS deliveries(id TEXT PRIMARY KEY,player TEXT NOT NULL,label TEXT NOT NULL,contents BLOB NOT NULL,status TEXT NOT NULL,created INTEGER NOT NULL)");
                s.execute("CREATE TABLE IF NOT EXISTS reward_claims(player TEXT NOT NULL,reward TEXT NOT NULL,delivery TEXT NOT NULL,PRIMARY KEY(player,reward))");
                s.execute("CREATE TABLE IF NOT EXISTS donations(museum TEXT NOT NULL,artifact TEXT NOT NULL,player TEXT NOT NULL,name TEXT NOT NULL,created INTEGER NOT NULL,tx TEXT NOT NULL,status TEXT NOT NULL,PRIMARY KEY(museum,artifact))");
                s.execute("CREATE TABLE IF NOT EXISTS escrows(session TEXT PRIMARY KEY,player TEXT NOT NULL,contents BLOB NOT NULL,status TEXT NOT NULL,created INTEGER NOT NULL)");
                s.execute("CREATE INDEX IF NOT EXISTS deliveries_player ON deliveries(player,status)");
                s.execute("CREATE UNIQUE INDEX IF NOT EXISTS excavation_reference ON operations(reference) WHERE kind='EXCAVATE' AND state<>'CANCELLED'");
                s.execute("PRAGMA user_version=2");
            }
        } catch (Exception e) { throw new StorageException("Cannot open archaeology SQLite database", e); }
    }
    public int recoverUncertain() {
        return transaction(() -> update("UPDATE operations SET state='REVIEW' WHERE state='PREPARED'")
                + update("UPDATE deliveries SET status='REVIEW' WHERE status='DELIVERING'")
                + update("UPDATE escrows SET status='REVIEW' WHERE status='OPEN'")
                + update("UPDATE donations SET status='REVIEW' WHERE status='PREPARED'"));
    }
    public void putRecord(String kind, String id, String data) {
        update("INSERT INTO records(kind,id,data) VALUES(?,?,?) ON CONFLICT(kind,id) DO UPDATE SET data=excluded.data", kind, id, data);
    }
    public Map<String, String> records(String kind) {
        Map<String, String> result = new LinkedHashMap<>();
        query("SELECT id,data FROM records WHERE kind=? ORDER BY id", r -> { result.put(r.getString(1), r.getString(2)); return 0; }, kind);
        return result;
    }
    public void deleteRecord(String kind, String id) { update("DELETE FROM records WHERE kind=? AND id=?", kind, id); }
    public boolean recordAction(ActionRecord action) { return transaction(() -> recordActionInternal(action)); }
    private boolean recordActionInternal(ActionRecord a) {
        if (a == null) return false;
        long now = System.currentTimeMillis();
        if (update("INSERT OR IGNORE INTO events VALUES(?,?,?,?,?)", a.event(), a.player(), a.item(), a.action(), now) == 0) return false;
        update("INSERT INTO progress VALUES(?,?,?,?,?) ON CONFLICT(player,item,action) DO UPDATE SET count=count+1",
                a.player(), a.item(), a.action(), 1, now);
        if (a.artifact() != null) update("INSERT OR IGNORE INTO unlocks VALUES(?,?,?)", a.player(), a.artifact(), now);
        return true;
    }
    public Set<String> unlocks(String player) { return new HashSet<>(query("SELECT artifact FROM unlocks WHERE player=?", r -> r.getString(1), player)); }
    public List<Progress> progress(String player) {
        return query("SELECT item,action,count,first_at FROM progress WHERE player=? ORDER BY first_at,item", r ->
                new Progress(r.getString(1), r.getString(2), r.getInt(3), r.getLong(4)), player);
    }
    public Set<String> claimedRewards(String player) { return new HashSet<>(query("SELECT reward FROM reward_claims WHERE player=?", r -> r.getString(1), player)); }
    public String reserveReward(String player, String reward, Set<String> requires, String label, byte[] items) {
        return transaction(() -> {
            if (!unlocks(player).containsAll(requires)) throw new IllegalStateException("尚未满足奖励条件。");
            if (claimedRewards(player).contains(reward)) throw new IllegalStateException("这项奖励已经领取或进入待领取列表。");
            String delivery = insertDelivery(player, label, items);
            update("INSERT INTO reward_claims VALUES(?,?,?)", player, reward, delivery);
            return delivery;
        });
    }
    public String createDelivery(String player, String label, byte[] contents) { return transaction(() -> insertDelivery(player, label, contents)); }
    private String insertDelivery(String player, String label, byte[] contents) {
        String id = UUID.randomUUID().toString();
        update("INSERT INTO deliveries VALUES(?,?,?,?,?,?)", id, player, label, contents, "PENDING", System.currentTimeMillis());
        return id;
    }
    public List<Delivery> deliveries(String player) {
        return query("SELECT id,player,label,contents,status FROM deliveries WHERE player=? AND status IN ('PENDING','REVIEW') ORDER BY created",
                r -> new Delivery(r.getString(1), r.getString(2), r.getString(3), r.getBytes(4), r.getString(5)), player);
    }
    public boolean startDelivery(String id, String player) { return update("UPDATE deliveries SET status='DELIVERING' WHERE id=? AND player=? AND status='PENDING'", id, player) == 1; }
    public void finishDelivery(String id) {
        if (update("UPDATE deliveries SET status='DELIVERED' WHERE id=? AND status='DELIVERING'", id) != 1)
            throw new IllegalStateException("Delivery state changed: " + id);
    }
    public void reviewDelivery(String id) { update("UPDATE deliveries SET status='REVIEW' WHERE id=? AND status='DELIVERING'", id); }
    public void openEscrow(String session, String player, byte[] contents) {
        update("INSERT INTO escrows VALUES(?,?,?,?,?)", session, player, contents, "OPEN", System.currentTimeMillis());
    }
    public void saveEscrow(String session, byte[] contents) {
        if (update("UPDATE escrows SET contents=? WHERE session=? AND status='OPEN'", contents, session) != 1)
            throw new IllegalStateException("修复会话不可用，请联系管理员。");
    }
    public byte[] escrowContents(String session) {
        List<byte[]> data = query("SELECT contents FROM escrows WHERE session=? AND status='OPEN'", r -> r.getBytes(1), session);
        if (data.isEmpty()) throw new IllegalStateException("修复会话不可用。");
        return data.getFirst();
    }
    private byte[] ownedEscrowContents(String session, String player) {
        List<byte[]> data = query("SELECT contents FROM escrows WHERE session=? AND player=? AND status='OPEN'", r -> r.getBytes(1), session, player);
        if (data.isEmpty()) throw new IllegalStateException("修复会话所有者不匹配或会话已关闭。");
        return data.getFirst();
    }
    public String closeEscrow(String session, String player, String label, boolean empty) {
        return transaction(() -> {
            byte[] contents = ownedEscrowContents(session, player);
            String delivery = empty ? null : insertDelivery(player, label, contents);
            update("DELETE FROM escrows WHERE session=? AND player=? AND status='OPEN'", session, player);
            return delivery;
        });
    }
    public String craft(String session, String player, String recipe, byte[] nextContents, byte[] output, ActionRecord action) {
        return transaction(() -> {
            byte[] previous = ownedEscrowContents(session, player);
            saveEscrow(session, nextContents);
            String delivery = insertDelivery(player, "修复产物：" + recipe, output);
            update("INSERT INTO operations VALUES(?,?,?,?,?,?,?)", UUID.randomUUID().toString(), player, "RESTORE", recipe,
                    "COMMITTED", previous, System.currentTimeMillis());
            recordActionInternal(action);
            return delivery;
        });
    }
    public String prepareExcavation(String reference, String player, byte[] output) {
        return transaction(() -> {
            if (!query("SELECT id FROM operations WHERE kind='EXCAVATE' AND reference=? AND state<>'CANCELLED'", r -> r.getString(1), reference).isEmpty())
                throw new IllegalStateException("此家具已有出土或待核查操作，不会重复发放：" + reference);
            String tx = UUID.randomUUID().toString();
            update("INSERT INTO operations VALUES(?,?,?,?,?,?,?)", tx, player, "EXCAVATE", reference, "PREPARED", output, System.currentTimeMillis());
            return tx;
        });
    }
    public void cancelExcavation(String tx) {
        if (update("UPDATE operations SET state='CANCELLED' WHERE id=? AND kind='EXCAVATE' AND state='PREPARED'", tx) != 1)
            throw new IllegalStateException("Excavation state changed");
    }
    public void commitExcavation(String tx, List<ActionRecord> actions) {
        transaction(() -> {
            if (update("UPDATE operations SET state='COMMITTED' WHERE id=? AND kind='EXCAVATE' AND state='PREPARED'", tx) != 1)
                throw new IllegalStateException("Excavation state changed");
            for (ActionRecord action : actions) recordActionInternal(action);
            return null;
        });
    }
    public Donation donation(String museum, String artifact) {
        List<Donation> data = query("SELECT museum,artifact,player,name,created,tx,status FROM donations WHERE museum=? AND artifact=?", RookieStorage::donationRow, museum, artifact);
        return data.isEmpty() ? null : data.getFirst();
    }
    public List<Donation> donations(String museum) {
        return query("SELECT museum,artifact,player,name,created,tx,status FROM donations WHERE museum=? ORDER BY created", RookieStorage::donationRow, museum);
    }
    private static Donation donationRow(ResultSet r) throws SQLException {
        return new Donation(r.getString(1), r.getString(2), r.getString(3), r.getString(4), r.getLong(5), r.getString(6), r.getString(7));
    }
    public String prepareDonation(String museum, String artifact, String player, String name, byte[] item) {
        return transaction(() -> {
            if (donation(museum, artifact) != null) throw new IllegalStateException("本馆已收录该藏品，或此藏品有待核查交易；未扣物品。");
            String tx = UUID.randomUUID().toString();
            long now = System.currentTimeMillis();
            update("INSERT INTO operations VALUES(?,?,?,?,?,?,?)", tx, player, "DONATE", museum + ":" + artifact, "PREPARED", item, now);
            update("INSERT INTO donations VALUES(?,?,?,?,?,?,?)", museum, artifact, player, name, now, tx, "PREPARED");
            return tx;
        });
    }
    public void commitDonation(String tx) {
        transaction(() -> {
            if (update("UPDATE donations SET status='COMMITTED' WHERE tx=? AND status='PREPARED'", tx) != 1)
                throw new IllegalStateException("Donation state changed");
            update("UPDATE operations SET state='COMMITTED' WHERE id=? AND state='PREPARED'", tx);
            return null;
        });
    }
    public List<String> reviews() {
        List<String> rows = new ArrayList<>();
        rows.addAll(query("SELECT id,player,kind,reference FROM operations WHERE state='REVIEW'", r -> "operation " + r.getString(1) + " " + r.getString(2) + " " + r.getString(3) + " " + r.getString(4)));
        rows.addAll(query("SELECT id,player,label FROM deliveries WHERE status='REVIEW'", r -> "delivery " + r.getString(1) + " " + r.getString(2) + " " + r.getString(3)));
        rows.addAll(query("SELECT session,player FROM escrows WHERE status='REVIEW'", r -> "escrow " + r.getString(1) + " " + r.getString(2)));
        return rows;
    }
    private int update(String sql, Object... args) {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            bind(statement, args); return statement.executeUpdate();
        } catch (SQLException e) { throw new StorageException("SQLite write failed", e); }
    }
    private <T> List<T> query(String sql, Mapper<T> mapper, Object... args) {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            bind(statement, args);
            try (ResultSet rows = statement.executeQuery()) {
                List<T> result = new ArrayList<>();
                while (rows.next()) result.add(mapper.read(rows));
                return result;
            }
        } catch (SQLException e) { throw new StorageException("SQLite read failed", e); }
    }
    private static void bind(PreparedStatement statement, Object[] args) throws SQLException {
        for (int i = 0; i < args.length; i++) {
            if (args[i] instanceof byte[] bytes) statement.setBytes(i + 1, bytes);
            else statement.setObject(i + 1, args[i]);
        }
    }
    private <T> T transaction(Work<T> work) {
        try {
            if (!connection.getAutoCommit()) return work.run();
            connection.setAutoCommit(false);
            try {
                T result = work.run();
                connection.commit();
                return result;
            } catch (SQLException | RuntimeException e) {
                try { connection.rollback(); } catch (SQLException rollback) { e.addSuppressed(rollback); }
                throw e;
            } finally { connection.setAutoCommit(true); }
        } catch (SQLException e) { throw new StorageException("SQLite transaction failed", e); }
    }
    @Override public void close() {
        try { connection.close(); } catch (SQLException e) { throw new StorageException("SQLite close failed", e); }
    }
}
