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
            .connectTimeout(Duration.ofSeconds(25))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    // Ищем любые ссылки внутри /shop/ (включая /item/, /catalog/, /mercari/, /yahuoku/, /rakuma/ и т.д.)
    private static final Pattern ITEM_PATTERN = Pattern.compile(
            "https://" + "sendico\\.com(?:/ru)?/shop/(?!catalog\\?)[a-zA-Z0-9_/-]+"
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

        System.out.println("Запуск мониторинга Sendico...");
        sendTelegramAlert("🤖 Парсер перезапущен с ожиданием прогрузки страницы...");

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
        String encodedBrand = URLEncoder.encode(brand, StandardCharsets.UTF_8);
        String targetUrl = "https://" + "://sendico.com" + encodedBrand + "&sort=created_desc";
        String readerUrl = "https://" + "r.jina.ai/" + targetUrl;

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(readerUrl))
                .timeout(Duration.ofSeconds(40))
                .header("X-No-Cache", "true")
                .header("X-Timeout", "25")
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
                .GET()
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());

        if (response.statusCode() != 200) {
            System.err.println("Статус ответа для " + brand + ": " + response.statusCode());
            return;
        }

        String body = response.body();
        Matcher matcher = ITEM_PATTERN.matcher(body);
        int foundForBrand = 0;

        while (matcher.find()) {
            String link = matcher.group();
            // Отсекаем общие разделы без ID товара (где слишком короткий путь)
            if (link.split("/").length < 6) continue;

            foundForBrand++;
            if (seenItems.add(link) && !isFirstRun) {
                String message = "🔥 Новый лот (" + brand + ")!\n" + link;
                System.out.println(message);
                sendTelegramAlert(message);
            }
        }

        System.out.println("Бренд " + brand + ": найдено карточек = " + foundForBrand);
        if (foundForBrand == 0) {
            // Выводим кусок ответа в логи Render, чтобы увидеть, что именно отдала страница
            System.out.println("Фрагмент ответа (" + brand + "): " + body.substring(0, Math.min(body.length(), 400)).replace("\n", " "));
        }
    }

    private static void sendTelegramAlert(String text) {
        try {
            String encodedText = URLEncoder.encode(text, StandardCharsets.UTF_8);
            String apiBase = "https://" + "api.telegram.org/bot";
            String urlString = apiBase + TG_BOT_TOKEN + "/sendMessage?chat_id=" + TG_CHAT_ID + "&text=" + encodedText;

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(urlString))
                    .timeout(Duration.ofSeconds(15))
                    .GET()
                    .build();

            httpClient.send(request, HttpResponse.BodyHandlers.discarding());
        } catch (Exception e) {
            System.err.println("Ошибка отправки в ТГ: " + e.getMessage());
        }
    }
}
