package com.rebooking.tools;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Random;

/**
 * Generates a larger synthetic dataset in the same JSON shape as the fixtures, for trying the
 * agent at volume. Seeded, so the same arguments always give the same files.
 *
 * <p>Usage: {@code DatasetGenerator <bookings> <seed> <outDir>}. The mix deliberately includes the
 * awkward cases: other currencies (one without a configured rate), multi-passenger groups,
 * round trips, bookings without any offer, and offers that are cheaper but worse.
 */
public final class DatasetGenerator {

    private record Route(String origin, String destination, int minutes, int basePrice, String currency, String carrier) {
    }

    private static final List<Route> ROUTES = List.of(
            new Route("JFK", "LAX", 380, 450, "USD", "AA"), new Route("SFO", "ORD", 255, 340, "USD", "UA"),
            new Route("SEA", "DEN", 200, 250, "USD", "AS"), new Route("MIA", "BOG", 215, 620, "USD", "AV"),
            new Route("ATL", "DFW", 140, 210, "USD", "DL"), new Route("BOS", "SFO", 395, 480, "USD", "B6"),
            new Route("LHR", "JFK", 475, 2100, "EUR", "BA"), new Route("CDG", "FCO", 120, 190, "EUR", "AF"),
            new Route("FRA", "MAD", 175, 230, "EUR", "LH"), new Route("AMS", "BCN", 135, 175, "EUR", "KL"),
            new Route("WAW", "LHR", 165, 260, "EUR", "LO"), new Route("LGW", "EDI", 85, 120, "GBP", "BA"));

    private static final String[] CABINS = {"ECONOMY", "ECONOMY", "ECONOMY", "ECONOMY", "ECONOMY", "ECONOMY",
            "BASIC_ECONOMY", "PREMIUM_ECONOMY", "BUSINESS", "BUSINESS"};
    private static final String[] CARRIERS = {"AA", "UA", "DL", "AS", "F9", "B6", "BA", "LH", "AF", "KL"};

    private final Random random;
    private final ObjectMapper mapper = new ObjectMapper()
            .setNodeFactory(JsonNodeFactory.withExactBigDecimals(true))
            .enable(SerializationFeature.INDENT_OUTPUT);
    private int offerSequence = 1;

    private DatasetGenerator(long seed) {
        this.random = new Random(seed);
    }

    public static void main(String[] args) throws IOException {
        int bookings = args.length > 0 ? Integer.parseInt(args[0]) : 1000;
        long seed = args.length > 1 ? Long.parseLong(args[1]) : 42;
        Path outDir = Path.of(args.length > 2 ? args[2] : "data");
        Files.createDirectories(outDir);
        new DatasetGenerator(seed).generate(bookings, outDir);
        System.out.println("Wrote " + bookings + " bookings to " + outDir.resolve("pnrs.json") + " and the matching feed to "
                + outDir.resolve("fares_feed.json"));
    }

    private void generate(int bookingCount, Path outDir) throws IOException {
        ObjectNode pnrsRoot = mapper.createObjectNode();
        ArrayNode pnrs = pnrsRoot.putArray("pnrs");
        ObjectNode feedRoot = mapper.createObjectNode();
        feedRoot.put("capturedAt", "2026-07-08T09:00:00Z");
        ArrayNode offers = feedRoot.putArray("offers");

        for (int i = 0; i < bookingCount; i++) {
            Route route = ROUTES.get(random.nextInt(ROUTES.size()));
            LocalDateTime departure = LocalDate.of(2026, 8, 1).plusDays(random.nextInt(150))
                    .atTime(5 + random.nextInt(17), random.nextInt(12) * 5);
            String cabin = CABINS[random.nextInt(CABINS.length)];
            int passengers = random.nextInt(10) < 7 ? 1 : 2 + random.nextInt(3);
            boolean refundable = cabin.equals("BUSINESS") ? random.nextInt(10) < 8 : random.nextInt(10) < 2;
            int stops = random.nextInt(10) < 8 ? 0 : 1;
            int bags = cabin.equals("BASIC_ECONOMY") ? 0 : cabin.equals("BUSINESS") ? 2 : 1;
            BigDecimal price = price(route.basePrice() * cabinFactor(cabin) * (0.85 + random.nextDouble() * 0.4));
            BigDecimal fee = refundable ? BigDecimal.ZERO : BigDecimal.valueOf(new int[]{0, 50, 75, 100, 150, 200}[random.nextInt(6)]);
            String flight = route.carrier() + (100 + random.nextInt(900));
            String fareBasis = "F" + (1000 + random.nextInt(9000));

            ObjectNode pnr = pnrs.addObject();
            pnr.put("pnr", pnrCode(i));
            pnr.put("passengers", passengers);
            ArrayNode itinerary = pnr.putArray("itinerary");
            segment(itinerary.addObject(), route.origin(), route.destination(), departure, route.minutes(), route.carrier(), flight,
                    stops, cabin, fareBasis);
            if (random.nextInt(100) < 5) {
                segment(itinerary.addObject(), route.destination(), route.origin(), departure.plusDays(7 + random.nextInt(14)),
                        route.minutes(), route.carrier(), route.carrier() + (100 + random.nextInt(900)), 0, cabin, "R" + (1000 + random.nextInt(9000)));
            }
            ObjectNode ticket = pnr.putObject("ticket");
            money(ticket.putObject("pricePerPassenger"), price, route.currency());
            money(ticket.putObject("totalPaid"), price.multiply(BigDecimal.valueOf(passengers)), route.currency());
            ticket.put("cabin", cabin);
            ticket.put("refundable", refundable);
            money(ticket.putObject("changeFeePerPassenger"), fee, route.currency());
            ticket.put("baggageIncludedPieces", bags);

            int offerCount = random.nextInt(10) < 2 ? 0 : 1 + random.nextInt(4);
            for (int k = 0; k < offerCount; k++) {
                offer(offers.addObject(), route, departure, cabin, price, refundable, bags, fee, flight, fareBasis, stops);
            }
        }
        mapper.writeValue(outDir.resolve("pnrs.json").toFile(), pnrsRoot);
        mapper.writeValue(outDir.resolve("fares_feed.json").toFile(), feedRoot);
    }

    private void offer(ObjectNode node, Route route, LocalDateTime departure, String cabin, BigDecimal paid, boolean refundable,
                       int bags, BigDecimal fee, String flight, String fareBasis, int bookedStops) {
        int kind = random.nextInt(10);
        boolean sameFlight = kind < 4;
        int shift = sameFlight ? 0 : (random.nextInt(8) - 2) * 45;
        int stops = sameFlight ? bookedStops : kind >= 8 ? bookedStops + 1 + random.nextInt(2) : bookedStops;
        String carrier = kind == 7 ? CARRIERS[random.nextInt(CARRIERS.length)] : route.carrier();
        String offerCabin = kind == 6 && cabin.equals("ECONOMY") ? "BASIC_ECONOMY" : cabin;
        int offerBags = offerCabin.equals("BASIC_ECONOMY") ? 0 : bags;
        boolean offerRefundable = kind == 5 ? false : refundable;
        // Most fares drift around the booked price; only occasionally is one clearly cheaper.
        double discount = random.nextInt(100) < 4 ? 0.7 + random.nextDouble() * 0.2 : 0.93 + random.nextDouble() * 0.25;
        BigDecimal price = price(paid.doubleValue() * discount);
        String currency = random.nextInt(10) < 2 ? "USD" : route.currency();
        if (!currency.equals(route.currency())) {
            price = price(price.doubleValue() * ("EUR".equals(route.currency()) ? 1.08 : 1.27));
        }
        LocalDateTime dep = departure.plusMinutes(shift);
        node.put("offerId", "OF-" + offerSequence++);
        ObjectNode r = node.putObject("route");
        r.put("origin", route.origin());
        r.put("destination", route.destination());
        r.put("departureDate", departure.toLocalDate().toString());
        node.put("carrier", carrier);
        node.put("flightNumber", sameFlight ? flight : carrier + (100 + random.nextInt(900)));
        node.put("departure", dep.toString().length() == 16 ? dep + ":00" : dep.toString());
        LocalDateTime arr = dep.plusMinutes(route.minutes() + stops * 90L);
        node.put("arrival", arr.toString().length() == 16 ? arr + ":00" : arr.toString());
        node.put("stops", stops);
        node.put("cabin", offerCabin);
        node.put("fareBasis", sameFlight && offerCabin.equals(cabin) ? fareBasis : "O" + (1000 + random.nextInt(9000)));
        money(node.putObject("price"), price, currency);
        node.put("refundable", offerRefundable);
        money(node.putObject("changeFeePerPassenger"), kind == 9 ? fee.add(BigDecimal.valueOf(50)) : fee, currency.equals(route.currency()) ? route.currency() : currency);
        node.put("baggageIncludedPieces", offerBags);
        node.put("seatsAvailable", random.nextInt(10));
    }

    private void segment(ObjectNode node, String origin, String destination, LocalDateTime departure, int minutes, String carrier,
                         String flight, int stops, String cabin, String fareBasis) {
        node.put("origin", origin);
        node.put("destination", destination);
        node.put("departure", withSeconds(departure));
        node.put("arrival", withSeconds(departure.plusMinutes(minutes + stops * 90L)));
        node.put("carrier", carrier);
        node.put("flightNumber", flight);
        node.put("stops", stops);
        node.put("cabin", cabin);
        node.put("fareBasis", fareBasis);
    }

    private static String withSeconds(LocalDateTime t) {
        String s = t.toString();
        return s.length() == 16 ? s + ":00" : s;
    }

    private static void money(ObjectNode node, BigDecimal amount, String currency) {
        node.put("amount", amount);
        node.put("currency", currency);
    }

    private static BigDecimal price(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_EVEN);
    }

    private static double cabinFactor(String cabin) {
        return switch (cabin) {
            case "BASIC_ECONOMY" -> 0.8;
            case "PREMIUM_ECONOMY" -> 1.6;
            case "BUSINESS" -> 3.2;
            default -> 1.0;
        };
    }

    private static String pnrCode(int index) {
        String letters = "ABCDEFGHJKLMNPQRSTUVWXYZ";
        StringBuilder sb = new StringBuilder();
        int n = index + 100_000;
        for (int i = 0; i < 6; i++) {
            sb.append(letters.charAt(n % letters.length()));
            n /= letters.length();
            if (i == 2) {
                n += index;
            }
        }
        return sb.toString();
    }
}
