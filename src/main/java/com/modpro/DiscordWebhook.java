package com.modpro;

import org.bukkit.ChatColor;
import org.bukkit.configuration.file.FileConfiguration;

import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.regex.Pattern;

public class DiscordWebhook {

    private static final Pattern MC_NAME = Pattern.compile("^[A-Za-z0-9_]{1,16}$");

    private final ModeratorPro pl;
    private final ExecutorService exec = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "ModeratorPro-Webhook");
        t.setDaemon(true);
        return t;
    });

    public DiscordWebhook(ModeratorPro pl) {
        this.pl = pl;
    }

    /**
     * @param report     true ise report-url kullanılır
     * @param colorKey   webhook.colors altındaki anahtar (BAN, MUTE, ...)
     * @param fields     embed alanları (sırası korunur)
     * @param playerName küçük resim için oyuncu adı (null olabilir)
     */
    public void send(boolean report, String colorKey, String title,
                     Map<String, String> fields, String playerName) {
        FileConfiguration c = pl.getConfig();
        if (!c.getBoolean("webhook.enabled", false) || exec.isShutdown()) return;

        String reportUrl = c.getString("webhook.report-url", "");
        String url = (report && reportUrl != null && !reportUrl.isBlank())
                ? reportUrl : c.getString("webhook.url", "");
        if (url == null || url.isBlank() || url.contains("BURAYA")) return;

        int color = parseColor(c.getString("webhook.colors." + colorKey, "#95a5a6"));

        StringBuilder sb = new StringBuilder(512);
        sb.append("{\"username\":\"").append(esc(c.getString("webhook.username", "ModeratorPro"))).append('"');
        String avatar = c.getString("webhook.avatar", "");
        if (avatar != null && !avatar.isBlank()) {
            sb.append(",\"avatar_url\":\"").append(esc(avatar)).append('"');
        }
        sb.append(",\"embeds\":[{\"title\":\"").append(esc(strip(title))).append('"');
        sb.append(",\"color\":").append(color);
        sb.append(",\"fields\":[");
        boolean first = true;
        for (Map.Entry<String, String> e : fields.entrySet()) {
            String v = strip(e.getValue());
            if (v.isBlank()) v = "-";
            if (!first) sb.append(',');
            first = false;
            sb.append("{\"name\":\"").append(esc(e.getKey())).append("\",\"value\":\"")
              .append(esc(v)).append("\",\"inline\":true}");
        }
        sb.append(']');
        if (c.getBoolean("webhook.thumbnail", true) && playerName != null && MC_NAME.matcher(playerName).matches()) {
            sb.append(",\"thumbnail\":{\"url\":\"https://mc-heads.net/avatar/").append(playerName).append("/128\"}");
        }
        sb.append(",\"footer\":{\"text\":\"").append(esc(c.getString("webhook.footer", "ModeratorPro"))).append("\"}");
        sb.append(",\"timestamp\":\"").append(Instant.now()).append("\"}]}");

        final String json = sb.toString();
        final String target = url;
        exec.submit(() -> post(target, json, true));
    }

    private void post(String url, String json, boolean retry) {
        HttpURLConnection con = null;
        try {
            con = (HttpURLConnection) new URL(url).openConnection();
            con.setRequestMethod("POST");
            con.setRequestProperty("Content-Type", "application/json");
            con.setRequestProperty("User-Agent", "ModeratorPro/1.0");
            con.setConnectTimeout(5000);
            con.setReadTimeout(5000);
            con.setDoOutput(true);
            try (OutputStream os = con.getOutputStream()) {
                os.write(json.getBytes(StandardCharsets.UTF_8));
            }
            int code = con.getResponseCode();
            if (code == 429 && retry) {
                long wait = 1000;
                try {
                    wait = (long) (Double.parseDouble(con.getHeaderField("Retry-After")) * 1000);
                } catch (Exception ignored) { }
                Thread.sleep(Math.min(Math.max(wait, 500), 5000));
                post(url, json, false);
            } else if (code >= 300) {
                pl.getLogger().warning("Discord webhook hata kodu: " + code);
            }
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            pl.getLogger().log(Level.WARNING, "Discord webhook gönderilemedi: " + e.getMessage());
        } finally {
            if (con != null) con.disconnect();
        }
    }

    public void shutdown() {
        exec.shutdown();
        try {
            exec.awaitTermination(3, TimeUnit.SECONDS);
        } catch (InterruptedException ignored) { }
    }

    private static int parseColor(String hex) {
        try {
            return Integer.parseInt(hex.replace("#", ""), 16);
        } catch (Exception e) {
            return 0x95a5a6;
        }
    }

    private static String strip(String s) {
        return s == null ? "" : ChatColor.stripColor(ModeratorPro.color(s));
    }

    private static String esc(String s) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder(s.length() + 8);
        for (char ch : s.toCharArray()) {
            switch (ch) {
                case '"' -> b.append("\\\"");
                case '\\' -> b.append("\\\\");
                case '\n' -> b.append("\\n");
                case '\r' -> b.append("\\r");
                case '\t' -> b.append("\\t");
                default -> {
                    if (ch < 0x20) b.append(String.format("\\u%04x", (int) ch));
                    else b.append(ch);
                }
            }
        }
        return b.toString();
    }
}
