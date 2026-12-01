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
    private static final String P = new String(new char[]{'h','t','t','p','s',':','/','/'});
    private static final String SENDICO_HOST = new String(new char[]{'s','e','n','d','i','c','o','.','c','o','m'});
    private static final String TG_HOST = new String(new char[]{'a','p','i','.','t','e','l','e','g','r','a','m','.','o','r','g'});
    private static final String MERCARI_HOST = new String(new char[]{'j','p','.','m','e','r','c','a','r','i','.','c','o','m'});
    private static final String YAHOO_SEARCH_HOST = new String(new char[]{'a','u','c','t','i','o','n','s','.','y','a','h','o','o','.','c','o','.','j','p'});
    private static final String YAHOO_ITEM_HOST = "page." + YAHOO_SEARCH_HOST;
    private static final String RAKUMA_HOST = new String(new char[]{'f','r','i','l','.','j','p'});
    private static final String RAKUMA_ITEM_HOST = "item." + RAKUMA_HOST;

    private static final String TOKEN = "9206011248:AAEMcGmrM4T3Hn10Uu2UBz0Kx78sFIw2uzw";
    private static final String CHAT_ID = "6528358617";
    private static final List<String> BRANDS = List.of("ナンバーナイン", "ラフシモンズ", "ゴーシャ", "リックオウエンス");
    private static final Set<String> seen = new HashSet<>();
    private static boolean firstRun = true;
    private static final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20)).followRedirects(HttpClient.Redirect.NORMAL).build();
    private static final Pattern Y_ID = Pattern.compile("yahoo\\.co\\.jp/jp/auction/([a-zA-Z0-9]+)");
    private static final Pattern R_ID = Pattern.compile("fril\\.jp/([a-f0-9]{32})");
    private static final Pattern PRICE_RX = Pattern.compile("(?:¥|￥|円)\\s*([0-9]{1,3}(?:,[0-9]{3})+)|([0-9]{1,3}(?:,[0-9]{3})+)\\s*(?:¥|￥|円)|\"price\"\\s*:\\s*\"?([0-9]{3,7})\"?");
    private static final Pattern OG_IMG = Pattern.compile("property=[\"']og:image[\"']\\s+content=[\"']([^\"']+)[\"']|content=[\"']([^\"']+)[\"']\\s+property=[\"']og:image[\"']");

    public static void main(String[] args) throws Exception {
        int port = Integer.parseInt(System.getenv().getOrDefault("PORT", "10000"));
        HttpServer srv = HttpServer.create(new InetSocketAddress(port), 0);
        srv.createContext("/", ex -> {
            byte[] b = "OK".getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(200, b.length);
            try (OutputStream os = ex.getResponseBody()) { os.write(b); }
        });
        srv.start();
        sendText("🤖 Финальная версия запущена! Ссылки починены, память оптимизирована. Собираю базу...");

        try (Playwright pw = Playwright.create();
             Browser br = pw.chromium().launch(new BrowserType.LaunchOptions()
                     .setHeadless(true)
                     .setArgs(List.of("--no-sandbox", "--disable-dev-shm-usage", "--disable-gpu", "--blink-settings=imagesEnabled=false")))) {

            BrowserContext ctx = br.newContext(new Browser.NewContextOptions()
                    .setUserAgent("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36"));

            while (true) {
                try {
                    for (String b : BRANDS) {
                        checkMercari(ctx, b); Thread.sleep(2500);
                        checkYahoo(b); Thread.sleep(1500);
                        checkRakuma(b); Thread.sleep(1500);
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

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }

    private static String makeSendicoLink(String shop, String id) {
        return P + SENDICO_HOST + "/ru/shop/" + shop + "/catalog/" + id;
    }

    @SuppressWarnings("unchecked")
    private static void checkMercari(BrowserContext ctx, String brand) {
        try (Page page = ctx.newPage()) {
            String url = P + MERCARI_HOST + "/search?keyword=" + enc(brand) + "&sort=created_time&order=desc&status=on_sale";
            page.navigate(url, new Page.NavigateOptions().setTimeout(35000));
            page.waitForTimeout(4500);
            List<Map<String, String>> items = (List<Map<String, String>>) page.evaluate(
                "() => Array.from(document.querySelectorAll('a[href*=\"/item/m\"]')).map(a => {" +
                "const href = a.getAttribute('href') || '';" +
                "const imgEl = a.querySelector('img');" +
                "const img = imgEl ? (imgEl.src || imgEl.getAttribute('data-src') || '') : '';" +
                "const txt = a.innerText || '';" +
                "const m = txt.match(/[0-9]{1,3}(?:,[0-9]{3})+/);" +
                "return { href, img, price: m ? m.at(0) + ' ¥' : 'Уточнить на сайте' }; })"
            );
            for (Map<String, String> it : items) {
                String href = it.get("href");
                if (href == null || !href.contains("/item/")) continue;
                String id = href.substring(href.indexOf("/item/") + 6);
                int q = id.indexOf('?');
                if (q != -1) id = id.substring(0, q);
                int s = id.indexOf('/');
                if (s != -1) id = id.substring(0, s);
                if (id.isEmpty()) continue;
                String link = makeSendicoLink("mercari", id);
                if (seen.add(link) && !firstRun) {
                    alert("Mercari", brand, it.get("price"), link, it.get("img"));
                }
            }
        } catch (Exception ignored) {}
    }

    private static void checkYahoo(String brand) {
        String url = P + YAHOO_SEARCH_HOST + "/search/search?p=" + enc(brand) + "&va=" + enc(brand) + "&s1=new&o1=d";
        String html = getHtml(url);
        if (html == null) return;
        Matcher m = Y_ID.matcher(html);
        while (m.find()) {
            String id = m.group(1);
            String link = makeSendicoLink("yahuoku", id);
            if (seen.add(link) && !firstRun) {
                String itemHtml = getHtml(P + YAHOO_ITEM_HOST + "/jp/auction/" + id);
                String src = itemHtml != null ? itemHtml : html.substring(Math.max(0, m.start() - 1500), Math.min(html.length(), m.end() + 2000));
                alert("Yahoo Auctions", brand, findPrice(src), link, findOgImg(src));
            }
        }
    }

    private static void checkRakuma(String brand) {
        String url = P + RAKUMA_HOST + "/s?query=" + enc(brand) + "&sort=created_at&order=desc";
        String html = getHtml(url);
        if (html == null) return;
        Matcher m = R_ID.matcher(html);
        while (m.find()) {
            String id = m.group(1);
            String link = makeSendicoLink("rakuma", id);
            if (seen.add(link) && !firstRun) {
                String itemHtml = getHtml(P + RAKUMA_ITEM_HOST + "/" + id);
                String src = itemHtml != null ? itemHtml : html.substring(Math.max(0, m.start() - 1500), Math.min(html.length(), m.end() + 2000));
                alert("Rakuma", brand, findPrice(src), link, findOgImg(src));
            }
        }
    }

    private static String findPrice(String s) {
        Matcher m = PRICE_RX.matcher(s);
        if (m.find()) {
            String val = m.group(1) != null ? m.group(1) : (m.group(2) != null ? m.group(2) : m.group(3));
            return val + " ¥";
        }
        return "Уточнить на сайте";
    }

    private static String findOgImg(String s) {
        Matcher m = OG_IMG.matcher(s);
        if (m.find()) {
            return m.group(1) != null ? m.group(1) : m.group(2);
        }
        return "";
    }

    private static String getHtml(String url) {
        try {
            HttpResponse<String> r = http.send(HttpRequest.newBuilder().uri(URI.create(url)).timeout(Duration.ofSeconds(20)).header("User-Agent", "Mozilla/5.0").GET().build(), HttpResponse.BodyHandlers.ofString());
            return r.statusCode() == 200 ? r.body() : null;
        } catch (Exception e) { return null; }
    }

    private static void alert(String market, String brand, String price, String link, String img) {
        String msg = "🔥 Новый лот на " + market + "\n🏷 Бренд: " + brand + "\n💴 Цена: " + price + "\n\n👉 Открыть товар:\n" + link;
        if (img != null && img.startsWith("http") && sendPhoto(img, msg)) return;
        sendText(msg);
    }

    private static boolean sendPhoto(String photo, String cap) {
        try {
            String url = P + TG_HOST + "/bot" + TOKEN + "/sendPhoto?chat_id=" + CHAT_ID + "&photo=" + enc(photo) + "&caption=" + enc(cap);
            return http.send(HttpRequest.newBuilder().uri(URI.create(url)).timeout(Duration.ofSeconds(15)).GET().build(), HttpResponse.BodyHandlers.discarding()).statusCode() == 200;
        } catch (Exception e) { return false; }
    }

    private static void sendText(String txt) {
        try {
            String url = P + TG_HOST + "/bot" + TOKEN + "/sendMessage?chat_id=" + CHAT_ID + "&text=" + enc(txt);
            http.send(HttpRequest.newBuilder().uri(URI.create(url)).timeout(Duration.ofSeconds(15)).GET().build(), HttpResponse.BodyHandlers.discarding());
        } catch (Exception ignored) {}
    }
}
