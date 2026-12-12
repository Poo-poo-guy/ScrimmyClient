package com.scrimmy.client.island;

import com.google.gson.JsonParser;
import java.net.URI;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;

/** The sole optional internet path. All request and response work runs on a worker. */
public final class IslandWeather {
    private volatile int generation;
    private volatile boolean allowed;
    private CompletableFuture<String> pending;
    private double next;
    public String value = "n/a";
    public static double[] coordinates(String text) {
        try {
            String[] parts = text.split(","); if(parts.length != 2) return null;
            double lat = Double.parseDouble(parts[0].trim()), lon = Double.parseDouble(parts[1].trim());
            return Double.isFinite(lat) && Double.isFinite(lon) && Math.abs(lat)<=90 && Math.abs(lon)<=180 ? new double[]{lat,lon} : null;
        } catch (RuntimeException ignored) { return null; }
    }
    public void cancel() {
        allowed = false;
        generation++;
        if(pending != null) pending.cancel(true);
        pending = null; value = "n/a";
    }
    public void tick(boolean permission, String location, double interval, double now) {
        if(!permission) { if(allowed || pending != null) cancel(); return; }
        allowed = true;
        if(pending != null && pending.isDone()) { value = pending.getNow("n/a"); pending = null; }
        if(pending != null || now < next) return;
        next = now + Math.max(600,interval);
        double[] point = coordinates(location); if(point == null) { value="n/a"; return; }
        int ticket=generation;
        pending = CompletableFuture.supplyAsync(() -> lookup(point[0],point[1],ticket)).completeOnTimeout("n/a",5,java.util.concurrent.TimeUnit.SECONDS);
    }
    private String lookup(double lat,double lon,int ticket) {
        HttpURLConnection request = null;
        try {
            if(!allowed || ticket != generation || Thread.currentThread().isInterrupted()) return "n/a";
            request = (HttpURLConnection)URI.create("https://api.open-meteo.com/v1/forecast?latitude="+lat+"&longitude="+lon+"&current=temperature_2m,weather_code").toURL().openConnection();
            request.setConnectTimeout(3000); request.setReadTimeout(3000); request.setInstanceFollowRedirects(false);
            if(!allowed || ticket != generation) return "n/a";
            try(var stream=request.getInputStream()) {
                byte[] bytes=stream.readNBytes(16384);
                var current=JsonParser.parseString(new String(bytes,StandardCharsets.UTF_8)).getAsJsonObject().getAsJsonObject("current");
                int code=current.get("weather_code").getAsInt();
                return Math.round(current.get("temperature_2m").getAsDouble())+" C " + (code==0 ? "Clear" : code<=3 ? "Cloudy" : code>=95 ? "Storm" : code>=71 && code<=86 ? "Snow" : "Rain");
            }
        } catch(Exception ignored) { return "n/a"; }
        finally { if(request != null) request.disconnect(); }
    }
}
