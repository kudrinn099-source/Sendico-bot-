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
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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
            .connectTimeout(Duration.ofSeconds(30))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    // Ищем ссылки на товары Sendico (независимо от протокола)
    private static final Pattern ITEM_PATTERN = Pattern.compile(
            "sendico\\.com(?:/ru)?/shop/(?!catalog\\?)[a-zA-Z0-9_/-]+"
    );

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

        System.out.println("Запуск мониторинга Sendico (URI Builder)...");
        sendTelegramAlert("🤖 Парсер обновлен! Запускаю проверку брендов...");

        while (true) {
            try {
                for (String brand : BRANDS) {
                    checkNewItems(brand);
                    Thread.sleep(10_000);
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

    private static void checkNewItems(String brand) throws Exception {
        // Собираем URL через URI, чтобы iOS/Safari не обрезал адрес при копировании
        URI sendicoUri = new URI(
                "https",
                "sendico.com",
                "/ru/shop/catalog",
                "search=" + brand + "&sort=created_desc",
                null
        );
        URI readerUri = new URI("https", "r.jina.ai", "/", null);
        String jsonBody = "{\"url\":\"" + sendicoUri.toASCIIString() + "\"}";

        System.out.println("Запрос для: " + sendicoUri.toASCIIString());

        HttpRequest request = HttpRequest.newBuilder()
                .uri(readerUri)
                .timeout(Duration.ofSeconds(45))
                .header("Content-Type", "application/json")
                .header("X-No-Cache", "true")
                .POST(HttpRequest.BodyPublishers.ofString(jsonBody))
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());

        if (response.statusCode() != 200) {
            System.err.println("Статус ответа для " + brand + ": " + response.statusCode() + " | " + response.body());
            return;
        }

        String body = response.body();
        Matcher matcher = ITEM_PATTERN.matcher(body);
        int foundForBrand = 0;

        while (matcher.find()) {
            String path = matcher.group();
            if (path.split("/").length < 4) continue;

            String fullLink = "https://" + path;
            foundForBrand++;
            if (seenItems.add(fullLink) && !isFirstRun) {
                String message = "🔥 Новый лот (" + brand + ")!\n" + fullLink;
                System.out.println(message);
                sendTelegramAlert(message);
            }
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
