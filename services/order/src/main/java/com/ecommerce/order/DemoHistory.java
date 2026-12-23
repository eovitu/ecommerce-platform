package com.ecommerce.order;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Pedidos de exemplo para o painel ter o que mostrar. Grava direto nas tabelas: sem reservas, sem mexer no
 * estoque e sem eventos, e nunca deixa pedido aguardando pagamento para os processos em segundo plano.
 */
final class DemoHistory {

    private static final int DAYS = 60;
    private static final int ORDERS = 260;
    private static final ZoneId ZONE = SalesQueries.ZONE;

    record Item(String slug, String name, String price) {
    }

    /** Os mesmos do catálogo de exemplo; o DemoSeedTest acusa se divergirem. */
    static final List<Item> PRODUCTS = List.of(
            new Item("fone-grafite", "Fone Grafite", "1299.90"),
            new Item("mouse-sem-fio", "Mouse Marfim", "389.90"),
            new Item("fone-salvia", "Fone Sálvia", "749.90"),
            new Item("caixa-de-som-bluetooth", "Caixa Disco", "649.90"),
            new Item("teclado-areia", "Teclado Areia", "899.90"),
            new Item("fones-sem-fio-creme", "Fones Creme", "459.90"),
            new Item("microfone-estudio", "Microfone Estúdio", "2190.00"),
            new Item("teclado-edicao-limitada", "Teclado Menta", "1490.00"),
            new Item("teclado-mecanico", "Teclado Carbono", "599.90"),
            new Item("caixa-seixo", "Caixa Seixo", "279.90"),
            new Item("luminaria-de-mesa", "Luminária Braço", "529.90"),
            new Item("fone-prata", "Fone Prata", "1299.90"),
            new Item("microfone-usb", "Microfone de Mesa", "799.90"),
            new Item("fones-sem-fio-preto", "Fones Pretos", "349.90"),
            new Item("cabo-trancado", "Cabo Trançado", "89.90"));

    private static final List<String> CUSTOMERS = List.of("Ana Ribeiro", "Bruno Carvalho", "Camila Nogueira",
            "Diego Farias", "Elisa Monteiro", "Felipe Andrade", "Gabriela Pires", "Heitor Sampaio", "Isabela Moura",
            "João Batista Lima", "Larissa Teixeira", "Marcos Vinícius Rocha", "Natália Freitas", "Otávio Mendes");

    private DemoHistory() {
    }

    static void create(JdbcClient db) {
        Random random = new Random(20260101);
        List<Instant> moments = moments(random);
        OrderStatus[] statuses = statuses(random);
        for (int index = 0; index < ORDERS; index++) {
            int customer = index < CUSTOMERS.size() ? index : random.nextInt(CUSTOMERS.size());
            insert(db, random, index, customer, moments.get(index), statuses[index]);
        }
    }

    /** Do mais antigo ao mais novo, com mais movimento no fim de semana e um leve crescimento. */
    private static List<Instant> moments(Random random) {
        Instant latest = Instant.now().minusSeconds(1800);
        LocalDate first = LocalDate.now(ZONE).minusDays(DAYS - 1);
        double[] weights = new double[DAYS];
        double sum = 0;
        for (int day = 0; day < DAYS; day++) {
            DayOfWeek weekday = first.plusDays(day).getDayOfWeek();
            boolean weekend = weekday == DayOfWeek.SATURDAY || weekday == DayOfWeek.SUNDAY;
            weights[day] = (weekend ? 1.6 : 1.0) * (0.8 + 0.4 * day / (DAYS - 1));
            sum += weights[day];
        }
        List<Instant> moments = new ArrayList<>();
        double accumulated = 0;
        for (int day = 0; day < DAYS; day++) {
            accumulated += weights[day];
            int count = (int) Math.round(accumulated / sum * ORDERS) - moments.size();
            Instant open = first.plusDays(day).atTime(LocalTime.of(8, 0)).atZone(ZONE).toInstant();
            Instant close = open.plusSeconds(15 * 3600);
            // Hoje só vai até meia hora atrás.
            if (close.isAfter(latest)) {
                close = latest;
                open = open.isAfter(latest) ? first.plusDays(day).atStartOfDay(ZONE).toInstant() : open;
                open = open.isAfter(latest) ? latest.minusSeconds(3600) : open;
            }
            long window = close.getEpochSecond() - open.getEpochSecond();
            double[] fractions = random.doubles(count).sorted().toArray();
            for (double fraction : fractions) {
                moments.add(open.plusSeconds((long) (fraction * window)));
            }
        }
        return moments;
    }

    /** Os mais recentes ainda estão pagos ou a caminho; o resto quase todo chegou. */
    private static OrderStatus[] statuses(Random random) {
        OrderStatus[] statuses = new OrderStatus[ORDERS];
        statuses[ORDERS - 25] = OrderStatus.RECONCILIACAO_PENDENTE;
        statuses[ORDERS - 48] = OrderStatus.RECONCILIACAO_PENDENTE;
        int recent = 0;
        for (int index = ORDERS - 1; index >= 0; index--) {
            boolean cancelled = random.nextInt(100) < 7;
            if (statuses[index] != null) {
                continue;
            }
            if (cancelled) {
                statuses[index] = OrderStatus.CANCELADO;
                continue;
            }
            statuses[index] = recent < 8 ? OrderStatus.PAGO
                    : recent < 20 ? OrderStatus.ENVIADO : OrderStatus.ENTREGUE;
            recent++;
        }
        return statuses;
    }

    private static void insert(JdbcClient db, Random random, int index, int customer, Instant created,
            OrderStatus status) {
        Map<Item, Integer> lines = new LinkedHashMap<>();
        int products = random.nextInt(10) < 6 ? 1 : random.nextInt(10) < 7 ? 2 : 3;
        while (lines.size() < products) {
            // O menor de dois sorteios: os primeiros da lista vendem mais.
            int product = Math.min(random.nextInt(PRODUCTS.size()), random.nextInt(PRODUCTS.size()));
            lines.put(PRODUCTS.get(product), random.nextInt(10) < 8 ? 1 : 2);
        }
        BigDecimal total = lines.entrySet().stream()
                .map(line -> new BigDecimal(line.getKey().price()).multiply(BigDecimal.valueOf(line.getValue())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        UUID id = id("order:" + index);
        Instant processed = created.plusSeconds(20 + random.nextInt(600));
        boolean cancelled = status == OrderStatus.CANCELADO;
        boolean late = status == OrderStatus.RECONCILIACAO_PENDENTE;
        Instant expires = created.plusSeconds(900);
        // Pagamento atrasado é aprovado depois de vencer; cancelamento acontece no vencimento.
        Instant settled = late ? expires.plusSeconds(5) : cancelled ? expires : processed;
        db.sql("""
                        INSERT INTO orders (id, user_id, customer_name, status, total, expires_at, created_at,
                                            updated_at)
                        VALUES (:id, :user, :name, :status, :total, :expires, :created, :updated)
                        """)
                .param("id", id).param("user", id("customer:" + customer)).param("name", CUSTOMERS.get(customer))
                .param("status", status.name()).param("total", total).param("expires", utc(expires))
                .param("created", utc(created)).param("updated", utc(settled)).update();
        lines.forEach((item, quantity) -> db.sql("""
                        INSERT INTO order_item (order_id, product_id, product_name, unit_price, quantity, image_url)
                        VALUES (:order, :product, :name, :price, :quantity, :image)
                        """)
                .param("order", id).param("product", id("product:" + item.slug())).param("name", item.name())
                .param("price", new BigDecimal(item.price())).param("quantity", quantity)
                .param("image", "/api/v1/media/" + item.slug() + "-1-800.webp").update());
        String payment = cancelled ? "CANCELADO" : late ? "RECONCILIACAO_PENDENTE" : "CONFIRMADO";
        db.sql("INSERT INTO payment (order_id, status, updated_at) VALUES (:order, :status, :updated)")
                .param("order", id).param("status", payment).param("updated", utc(settled)).update();
        if (!cancelled) {
            db.sql("""
                            INSERT INTO payment_attempt (id, order_id, method, scenario, status, process_after,
                                                         created_at, processed_at)
                            VALUES (:id, :order, 'PIX_SIMULADO', :scenario, 'APROVADA', :processed, :created,
                                    :processed)
                            """)
                    .param("id", id("attempt:" + index)).param("order", id)
                    .param("scenario", late ? "ATRASAR" : "APROVAR").param("created", utc(created))
                    .param("processed", utc(settled)).update();
        }
    }

    private static Object utc(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }

    private static UUID id(String key) {
        return UUID.nameUUIDFromBytes(key.getBytes(UTF_8));
    }
}
