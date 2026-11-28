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
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class SendicoSniper {

    private static final String TG_BOT_TOKEN = "9206011248:AAEMcGmrM4T3Hn10Uu2UBz0Kx78sFIw2uzw";
    private static final String TG_CHAT_ID = "6528358617";

    private static final List<String> BRANDS = List.of(
            "ナンバーナイン",
            "ラフシモンズ",
            "ゴーシャ"
    );

    private static final Set<String> seenItems = new HashSet<>();
    private static boolean isFirstRun = true;

    private static final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(15))
            .build();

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

        sendTelegramAlert("🤖 Обновляю логику поиска ссылок в браузере...");

        try (Playwright playwright = Playwright.create();
             Browser browser = playwright.chromium().launch(new BrowserType.LaunchOptions()
                     .setHeadless(true)
                     .setArgs(List.of("--no-sandbox", "--disable-dev-shm-usage", "--disable-blink-features=AutomationControlled")))) {

            BrowserContext context = browser.newContext(new Browser.NewContextOptions()
                    .setUserAgent("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36")
                    .setViewportSize(1280, 800));
            Page page = context.newPage();

            while (true) {
                try {
                    for (String brand : BRANDS) {
                        checkNewItems(page, brand);
                        Thread.sleep(5_000);
                    }

                    if (isFirstRun) {
                        isFirstRun = false;
                        String info = "✅ Первичная база собрана! Найдено активных лотов: " + seenItems.size();
                        System.out.println(info);
                        sendTelegramAlert(info);
                    }

                    Thread.sleep(60_000);
                } catch (Exception e) {
                    System.err.println("Ошибка при проверке: " + e.getMessage());
                    try {
                        Thread.sleep(30_000);
                    } catch (InterruptedException ignored) {}
                }
            }
        }
    }

    private static void checkNewItems(Page page, String brand) throws Exception {
        URI sendicoUri = new URI(
                "https",
                "sendico.com",
                "/ru/shop/catalog",
                "search=" + brand + "&sort=created_desc",
                null
        );

        page.navigate(sendicoUri.toASCIIString(), new Page.NavigateOptions().setTimeout(45000));
        // Ждём 10 секунд, чтобы прогрузились все товары и прошли проверки
        page.waitForTimeout(10000);

        String pageTitle = page.title();
        List<String> allLinks = (List<String>) page.evaluate(
                "() => Array.from(document.querySelectorAll('a')).map(a => a.href).filter(h => h && h.includes('sendico.com'))"
        );

        int foundForBrand = 0;
        List<String> sampleLinks = new ArrayList<>();

        for (String link : allLinks) {
            if (sampleLinks.size() < 5 && !link.endsWith("/catalog")) {
                sampleLinks.add(link);
            }
            // Отбираем ссылки на товары с любой площадки (Mercari, Yahuoku, Rakuma и др.)
            if (link.contains("/shop/") && !link.contains("/catalog?") && !link.endsWith("/shop") && !link.endsWith("/catalog")) {
                foundForBrand++;
                if (seenItems.add(link) && !isFirstRun) {
                    String message = "🔥 Новый лот (" + brand + ")!\n" + link;
                    System.out.println(message);
                    sendTelegramAlert(message);
                }
            }
        }

        // При самом первом проходе по первому бренду отправляем отчёт, что видит браузер
        if (isFirstRun && brand.equals(BRANDS.get(0))) {
            String debugMsg = "🔍 Диагностика браузера:\nЗаголовок: " + pageTitle +
                    "\nВсего ссылок на странице: " + allLinks.size() +
                    "\nПримеры: " + String.join("\n", sampleLinks);
            sendTelegramAlert(debugMsg);
        }

        System.out.println("Бренд " + brand + ": найдено карточек = " + foundForBrand);
    }

    private static void sendTelegramAlert(String text) {
        try {
            String encodedText = URLEncoder.encode(text, StandardCharsets.UTF_8);
            URI tgUri = URI.create("https://" + "api.telegram.org/bot" + TG_BOT_TOKEN + "/sendMessage?chat_id=" + TG_CHAT_ID + "&text=" + encodedText);

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(tgUri)
                    .timeout(Duration.ofSeconds(15))
                    .GET()
                    .build();

            httpClient.send(request, HttpResponse.BodyHandlers.discarding());
        } catch (Exception e) {
            System.err.println("Ошибка отправки в ТГ: " + e.getMessage());
        }
    }
}
