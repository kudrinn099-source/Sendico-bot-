import com.microsoft.playwright.*;
import com.sun.net.httpserver.HttpServer;
import java.io.OutputStream;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.regex.*;

public class SendicoSniper {
    private static final String TOKEN = "9206011248:AAEMcGmrM4T3Hn10Uu2UBz0Kx78sFIw2uzw";
    private static final String CHAT_ID = "6528358617";
    private static final List<String> BRANDS = List.of("ナンバーナイン", "ラフシモンズ", "ゴーシャ", "リックオウエンス");
    private static final Set<String> seen = new HashSet<>();
    private static boolean firstRun = true;
    private static final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20)).followRedirects(HttpClient.Redirect.NORMAL).build();
    private static final Pattern Y_ID = Pattern.compile("page\\.auctions\\.yahoo\\.co\\.jp/jp/auction/([a-zA-Z0-9]+)");
    private static final Pattern R_ID = Pattern.compile("item\\.fril\\.jp/([a-f0-9]{32})");
    private static final Pattern PRICE = Pattern.compile("([0-9]{1,3}(?:,[0-9]{3})+)\\s*円");
    private static final Pattern IMG = Pattern.compile("https://[^\"'\\s]+\\.(?:jpg|jpeg|png|webp)(?:\\?[^\"'\\s]*)?");

    public static void main(String[] args) throws Exception {
        int port = Integer.parseInt(System.getenv().getOrDefault("PORT", "10000"));
        HttpServer srv = HttpServer.create(new InetSocketAddress(port), 0);
        srv.createContext("/", ex -> {
            byte[] b = "OK".getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(200, b.length);
            try (OutputStream os = ex.getResponseBody()) { os.write(b); }
        });
        srv.start();
        sendText("🤖 Обновлён! Добавлен Rick Owens, фото, цена и кликабельные ссылки.");

        try (Playwright pw = Playwright.create();
             Browser br = pw.chromium().launch(new BrowserType.LaunchOptions().setHeadless(true).setArgs(List.of("--no-sandbox", "--disable-dev-shm-usage")))) {
            Page page = br.newContext(new Browser.NewContextOptions().setUserAgent("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")).newPage();
            while (true) {
                try {
                    for (String b : BRANDS) {
                        checkMercari(page, b); Thread.sleep(3000);
                        checkYahoo(b); Thread.sleep(2000);
                        checkRakuma(b); Thread.sleep(2000);
                    }
                    if (firstRun) {
                        firstRun = false;
                        sendText("✅ База по 4 брендам (включая Rick Owens) собрана! Лотов: " + seen.size());
                    }
                    Thread.sleep(45000);
                } catch (Exception e) {
                    try { Thread.sleep(20000); } catch (InterruptedException ignored) {}
                }
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static void checkMercari(Page page, String brand) {
        try {
            URI u = new URI("https", "://mercari.com", "/search", "keyword=" + brand + "&sort=created_time&order=desc&status=on_sale", null);
            page.navigate(u.toASCIIString(), new Page.NavigateOptions().setTimeout(35000));
            page.waitForTimeout(4500);
            List<Map<String, String>> items = (List<Map<String, String>>) page.evaluate(
                "() => Array.from(document.querySelectorAll('a[href*=\"/item/m\"]')).map(a => {" +
                "const href = a.getAttribute('href') || '';" +
                "const imgEl = a.querySelector('img');" +
                "const img = imgEl ? (imgEl.src || imgEl.getAttribute('data-src') || '') : '';" +
                "const m = (a.innerText || '').match(/[¥￥]?\\s*([0-9]{1,3}(?:,[0-9]{3})+)/);" +
                "return { href, img, price: m ? m[1] + ' ¥' : 'Цена на сайте' }; })"
            );
            for (Map<String, String> it : items) {
                String href = it.get("href");
                if (href == null || !href.contains("/item/")) continue;
                String id = href.substring(href.indexOf("/item/") + 6).split("[/?]")[0];
                if (id.isEmpty()) continue;
                String link = "https://" + "://sendico.com" + id;
                if (seen.add(link) && !firstRun) alert("Mercari", brand, it.get("price"), link, it.get("img"));
            }
        } catch (Exception ignored) {}
    }

    private static void checkYahoo(String brand) throws Exception {
        String html = getHtml(new URI("https", "auctions.yahoo.co.jp", "/search/search", "p=" + brand + "&va=" + brand + "&s1=new&o1=d", null));
        if (html == null) return;
        Matcher m = Y_ID.matcher(html);
        while (m.find()) {
            String link = "https://" + "://sendico.com" + m.group(1);
            if (seen.add(link) && !firstRun) {
                String ch = html.substring(Math.max(0, m.start() - 1200), Math.min(html.length(), m.end() + 1800));
                alert("Yahoo Auctions", brand, findPrice(ch), link, findImg(ch, "auctions.c.yimg.jp"));
            }
        }
    }

    private static void checkRakuma(String brand) throws Exception {
        String html = getHtml(new URI("https", "fril.jp", "/s", "query=" + brand + "&sort=created_at&order=desc", null));
        if (html == null) return;
        Matcher m = R_ID.matcher(html);
        while (m.find()) {
            String link = "https://" + "://sendico.com" + m.group(1);
            if (seen.add(link) && !firstRun) {
                String ch = html.substring(Math.max(0, m.start() - 1000), Math.min(html.length(), m.end() + 1500));
                alert("Rakuma", brand, findPrice(ch), link, findImg(ch, "img.fril.jp"));
            }
        }
    }

    private static String findPrice(String s) {
        Matcher m = PRICE.matcher(s);
        return m.find() ? m.group(1) + " ¥" : "Цена на сайте";
    }

    private static String findImg(String s, String host) {
        Matcher m = IMG.matcher(s);
        String fb = "";
        while (m.find()) {
            if (m.group().contains(host)) return m.group();
            if (fb.isEmpty()) fb = m.group();
        }
        return fb;
    }

    private static String getHtml(URI u) {
        try {
            HttpResponse<String> r = http.send(HttpRequest.newBuilder().uri(u).timeout(Duration.ofSeconds(20)).header("User-Agent", "Mozilla/5.0").GET().build(), HttpResponse.BodyHandlers.ofString());
            return r.statusCode() == 200 ? r.body() : null;
        } catch (Exception e) { return null; }
    }

    private static void alert(String market, String brand, String price, String link, String img) {
        String msg = "🔥 Новый лот на " + market + "\n🏷 Бренд: " + brand + "\n💴 Цена: " + price + "\n\n👉 Открыть:\n" + link;
        if (img != null && img.startsWith("http") && sendPhoto(img, msg)) return;
        sendText(msg);
    }

    private static boolean sendPhoto(String photo, String cap) {
        try {
            URI u = URI.create("https://" + "api.telegram.org/bot" + TOKEN + "/sendPhoto?chat_id=" + CHAT_ID + "&photo=" + URLEncoder.encode(photo, StandardCharsets.UTF_8) + "&caption=" + URLEncoder.encode(cap, StandardCharsets.UTF_8));
            return http.send(HttpRequest.newBuilder().uri(u).timeout(Duration.ofSeconds(15)).GET().build(), HttpResponse.BodyHandlers.discarding()).statusCode() == 200;
        } catch (Exception e) { return false; }
    }

    private static void sendText(String txt) {
        try {
            URI u = URI.create("https://" + "api.telegram.org/bot" + TOKEN + "/sendMessage?chat_id=" + CHAT_ID + "&text=" + URLEncoder.encode(txt, StandardCharsets.UTF_8));
            http.send(HttpRequest.newBuilder().uri(u).timeout(Duration.ofSeconds(15)).GET().build(), HttpResponse.BodyHandlers.discarding());
        } catch (Exception ignored) {}
    }
}
