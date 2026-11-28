import com.microsoft.playwright.*;
import com.sun.net.httpserver.HttpServer;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class SendicoSniper {

    private static final String TG_BOT_TOKEN = "9206011248:AAEMcGmrM4T3Hn10Uu2UBz0Kx78sFIw2uzw";
    private static final String TG_CHAT_ID = "6528358617";

    // Отслеживаемые бренды: Number (N)ine, Raf Simons, Gosha, Rick Owens
    private static final List<String> BRANDS = List.of(
            "ナンバーナイン",
            "ラフシモンズ",
            "ゴーシャ",
            "リックオウエンス"
    );

    private static final Set<String> seenItems = new HashSet<>();
    private static boolean isFirstRun = true;

    private static final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(20))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    // Паттерны для Yahoo Auctions и Rakuma
    private static final Pattern YAHOO_ID_PATTERN = Pattern.compile("page\\.auctions\\.yahoo\\.co\\.jp/jp/auction/([a-zA-Z0-9]+)");
    private static final Pattern RAKUMA_ID_PATTERN = Pattern.compile("item\\.fril\\.jp/([a-f0-9]{32})");
    private static final Pattern PRICE_PATTERN = Pattern.compile("([0-9]{1,3}(?:,[0-9]{3})+)\\s*円");
    private static final Pattern IMG_PATTERN = Pattern.compile("https://[^\"'\\s>]+\\.(?:jpg|jpeg|png|webp)(?:\\?[^\"'\\s>]*)?");

    public static void main(String[] args) throws Exception {
        int port = Integer.parseInt(System.getenv().getOrDefault("PORT", "10000"));
        HttpServer server = HttpServer.create(new InetSocketAddress(port), 0);
        server.createContext("/", exchange -> {
            byte[] bytes = "Bot is running!".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });
        server.start();

        sendTelegramText("🤖 Обновлён! Добавлен <b>Rick Owens</b>, фото, цена и активные ссылки.");

        try (Playwright playwright = Playwright.create();
             Browser browser = playwright.chromium().launch(new BrowserType.LaunchOptions()
                     .setHeadless(true)
                     .setArgs(List.of("--no-sandbox", "--disable-dev-shm-usage")))) {

            BrowserContext context = browser.newContext(new Browser.NewContextOptions()
                    .setUserAgent("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36"));
            Page page = context.newPage();

            while (true) {
                try {
                    for (String brand : BRANDS) {
                        checkMercari(page, brand);
                        Thread.sleep(3_000);
                        checkYahooAuctions(brand);
                        Thread.sleep(2_000);
                        checkRakuma(brand);
                        Thread.sleep(2_000);
                    }

                    if (isFirstRun) {
                        isFirstRun = false;
                        String info = "✅ Первичная база (4 бренда, включая Rick Owens) собрана! Активных лотов: <b>" + seenItems.size() + "</b>";
                        System.out.println(info);
                        sendTelegramText(info);
                    }

                    Thread.sleep(45_000);
                } catch (Exception e) {
                    System.err.println("Ошибка при проверке: " + e.getMessage());
                    try {
                        Thread.sleep(20_000);
                    } catch (InterruptedException ignored) {}
                }
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static void checkMercari(Page page, String brand) {
        try {
            URI mercariUri = new URI(
                    "https",
                    "://mercari.com",
                    "/search",
                    "keyword=" + brand + "&sort=created_time&order=desc&status=on_sale",
                    null
            );

            page.navigate(mercariUri.toASCIIString(), new Page.NavigateOptions().setTimeout(35000));
            page.waitForTimeout(4500);

            // Собираем ID, цену и картинку прямо из DOM карточек Mercari
            List<Map<String, String>> items = (List<Map<String, String>>) page.evaluate(
                    "() => Array.from(document.querySelectorAll('a[href*=\"/item/m\"]')).map(a => {" +
                    "  const href = a.getAttribute('href') || '';" +
                    "  const imgEl = a.querySelector('img');" +
                    "  const img = imgEl ? (imgEl.src || imgEl.getAttribute('data-src') || '') : '';" +
                    "  const text = (a.innerText || '').replace(/\\n+/g, ' ');" +
                    "  const priceMatch = text.match(/[¥￥]?\\s*([0-9]{1,3}(?:,[0-9]{3})+)/);" +
                    "  const price = priceMatch ? priceMatch[1] + ' ¥' : 'Цена на странице';" +
                    "  return { href, img, price };" +
                    "})"
            );

            for (Map<String, String> item : items) {
                String href = item.get("href");
                if (href == null || !href.contains("/item/")) continue;
                String itemId = href.substring(href.indexOf("/item/") + 6).split("[/?]")[0];
                if (itemId.isEmpty()) continue;

                String sendicoLink = "https://" + "://sendico.com" + itemId;
                if (seenItems.add(sendicoLink) && !isFirstRun) {
                    String price = item.getOrDefault("price", "Цена на странице");
                    String imgUrl = item.getOrDefault("img", "");
                    sendItemAlert("Mercari", brand, price, sendicoLink, imgUrl);
                }
            }
        } catch (Exception e) {
            System.err.println("Ошибка Mercari (" + brand + "): " + e.getMessage());
        }
    }

    private static void checkYahooAuctions(String brand) throws Exception {
        URI yahooUri = new URI(
                "https",
                "auctions.yahoo.co.jp",
                "/search/search",
                "p=" + brand + "&va=" + brand + "&s1=new&o1=d",
                null
        );

        String html = fetchHtml(yahooUri);
        if (html == null) return;

        Matcher matcher = YAHOO_ID_PATTERN.matcher(html);
        while (matcher.find()) {
            String itemId = matcher.group(1);
            String sendicoLink = "https://" + "://sendico.com" + itemId;

            if (seenItems.add(sendicoLink) && !isFirstRun) {
                // Ищем цену и фото рядом с упоминанием лота в HTML
                int start = Math.max(0, matcher.start() - 1200);
                int end = Math.min(html.length(), matcher.end() + 1800);
                String chunk = html.substring(start, end);

                String price = extractPrice(chunk);
                String imgUrl = extractImage(chunk, "auctions.c.yimg.jp");
                sendItemAlert("Yahoo Auctions", brand, price, sendicoLink, imgUrl);
            }
        }
    }

    private static void checkRakuma(String brand) throws Exception {
        URI rakumaUri = new URI(
                "https",
                "fril.jp",
                "/s",
                "query=" + brand + "&sort=created_at&order=desc",
                null
        );

        String html = fetchHtml(rakumaUri);
        if (html == null) return;

        Matcher matcher = RAKUMA_ID_PATTERN.matcher(html);
        while (matcher.find()) {
            String itemId = matcher.group(1);
            String sendicoLink = "https://" + "://sendico.com" + itemId;

            if (seenItems.add(sendicoLink) && !isFirstRun) {
                int start = Math.max(0, matcher.start() - 1000);
                int end = Math.min(html.length(), matcher.end() + 1500);
                String chunk = html.substring(start, end);

                String price = extractPrice(chunk);
                String imgUrl = extractImage(chunk, "img.fril.jp");
                sendItemAlert("Rakuma", brand, price, sendicoLink, imgUrl);
            }
        }
    }

    private static String extractPrice(String htmlChunk) {
        Matcher m = PRICE_PATTERN.matcher(htmlChunk);
        if (m.find()) {
            return m.group(1) + " ¥";
        }
        return "Цена на странице";
    }

    private static String extractImage(String htmlChunk, String preferredHost) {
        Matcher m = IMG_PATTERN.matcher(htmlChunk);
        String fallback = "";
        while (m.find()) {
            String url = m.group();
            if (url.contains(preferredHost)) {
                return url;
            }
            if (fallback.isEmpty()) {
                fallback = url;
            }
        }
        return fallback;
    }

    private static String fetchHtml(URI uri) {
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(uri)
                    .timeout(Duration.ofSeconds(20))
                    .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36")
                    .header("Accept-Language", "ja,en-US;q=0.9,en;q=0.8")
                    .GET()
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 200) {
                return response.body();
            }

        } catch (Exception e) {
System.err.println("Ошибка загрузки " + uri + ": " + e.getMessage());
}
return null;
}
private static void sendItemAlert(String market, String brand, String price, String link, String photoUrl) {
String caption = "🔥 Новый лот на " + market + "\n" +
"🏷 Бренд: " + brand + "\n" +
"💴 Цена: " + price + "\n\n" +
"👉 <a href="" + link + "">Открыть товар на Sendico\n" +
link;
System.out.println("Отправка лота: " + market + " | " + brand + " | " + price + " | " + link);
if (photoUrl != null && photoUrl.startsWith("http")) {
boolean sentWithPhoto = sendTelegramPhoto(photoUrl, caption);
if (sentWithPhoto) return;
}
sendTelegramText(caption);
}
private static boolean sendTelegramPhoto(String photoUrl, String captionHtml) {
try {
String encodedPhoto = URLEncoder.encode(photoUrl, StandardCharsets.UTF_8);
String encodedCaption = URLEncoder.encode(captionHtml, StandardCharsets.UTF_8);
String apiBase = "https://" + "api.telegram.org/bot" + TG_BOT_TOKEN;
URI tgUri = URI.create(apiBase + "/sendPhoto?chat_id=" + TG_CHAT_ID +
"&photo=" + encodedPhoto +
"&caption=" + encodedCaption +
"&parse_mode=HTML");
HttpRequest request = HttpRequest.newBuilder()
.uri(tgUri)
.timeout(Duration.ofSeconds(15))
.GET()
.build();
HttpResponse resp = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
return resp.statusCode() == 200;
} catch (Exception e) {
System.err.println("Не удалось отправить фото в ТГ: " + e.getMessage());
return false;
}
}
private static void sendTelegramText(String htmlText) {
try {
String encodedText = URLEncoder.encode(htmlText, StandardCharsets.UTF_8);
String apiBase = "https://" + "api.telegram.org/bot" + TG_BOT_TOKEN;
URI tgUri = URI.create(apiBase + "/sendMessage?chat_id=" + TG_CHAT_ID +
"&text=" + encodedText +
"&parse_mode=HTML");
HttpRequest request = HttpRequest.newBuilder()
.uri(tgUri)
.timeout(Duration.ofSeconds(15))
.GET()
.build();
httpClient.send(request, HttpResponse.BodyHandlers.discarding());
} catch (Exception e) {
System.err.println("Ошибка отправки текста в ТГ: " + e.getMessage());
}
}
}
