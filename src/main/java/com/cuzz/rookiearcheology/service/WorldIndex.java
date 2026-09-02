package com.cuzz.rookiearcheology.service;

import com.google.gson.Gson;
import com.cuzz.rookiearcheology.model.WorldRecords.*;
import com.cuzz.rookiearcheology.storage.RookieStorage;
import java.util.*;

public final class WorldIndex {
    private final RookieStorage store;
    private final Gson gson = new Gson();
    private final Map<String, NativeSite> sites = new LinkedHashMap<>();
    private final Map<String, Station> stations = new LinkedHashMap<>();
    private final Map<String, Museum> museums = new LinkedHashMap<>();
    private final Map<String, Exhibit> exhibits = new LinkedHashMap<>();
    public WorldIndex(RookieStorage store) {
        this.store = store;
        load("site", NativeSite.class, sites); load("station", Station.class, stations);
        load("museum", Museum.class, museums); load("exhibit", Exhibit.class, exhibits);
    }
    private <T> void load(String kind, Class<T> type, Map<String, T> target) {
        store.records(kind).forEach((id, data) -> target.put(id, gson.fromJson(data, type)));
    }
    private void put(String kind, String id, Object value) { store.putRecord(kind, id, gson.toJson(value)); }
    public Map<String, NativeSite> sites() { return Collections.unmodifiableMap(sites); }
    public Map<String, Station> stations() { return Collections.unmodifiableMap(stations); }
    public Map<String, Museum> museums() { return Collections.unmodifiableMap(museums); }
    public Map<String, Exhibit> exhibits() { return Collections.unmodifiableMap(exhibits); }
    public void put(NativeSite site) { put("site", site.id(), site); sites.put(site.id(), site); }
    public void put(Station station) { put("station", station.id(), station); stations.put(station.id(), station); }
    public void put(Museum museum) { put("museum", museum.id(), museum); museums.put(museum.id(), museum); }
    public void put(Exhibit exhibit) { put("exhibit", exhibit.id(), exhibit); exhibits.put(exhibit.id(), exhibit); }
    public void removeSite(String id) { store.deleteRecord("site", id); sites.remove(id); }
    public void removeStation(String id) { store.deleteRecord("station", id); stations.remove(id); }
    public void removeExhibit(String id) { store.deleteRecord("exhibit", id); exhibits.remove(id); }
    public NativeSite siteAt(Position pos) { return sites.values().stream().filter(s -> s.position().equals(pos)).findFirst().orElse(null); }
    public Station stationAt(Position pos) { return stations.values().stream().filter(s -> s.position().equals(pos)).findFirst().orElse(null); }
    public Museum museumAt(Position pos) { return museums.values().stream().filter(s -> s.position().equals(pos)).findFirst().orElse(null); }
    public boolean infrastructureAt(Position pos) {
        return stationAt(pos) != null || museumAt(pos) != null || exhibits.values().stream().anyMatch(e -> e.position().equals(pos)
                || new Position(e.position().world(), e.position().x(), e.position().y()+1, e.position().z()).equals(pos));
    }
    public boolean reserved(Position pos) { return siteAt(pos) != null || infrastructureAt(pos); }
}
