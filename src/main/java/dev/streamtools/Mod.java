package dev.streamtools;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.file.*;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.CompletionStage;
import java.util.regex.*;

/** Display only: never sends chat, commands or payments. */
public class Mod implements ClientModInitializer {
    enum Game { NONE, WHEEL, LAST, GUESS, MATH, AUCTION, BALLOON, HOLD, RACE, DUCK, ROCKET, LAVA, BOMB, CHESTS }

    static final List<String> recent = new ArrayList<>();
    static final Random RANDOM = new Random();
    static Game game = Game.NONE;
    static final List<String> players = new ArrayList<>();
    static String prize = "prize", question = "", result = "", bidder;
    static int answer, seconds = 60;
    static long end, timerEnd, nextStep;
    static double bid, earned, spent, tax;
    static String channel = "", day = LocalDate.now().toString();
    static WebSocket twitch;
    static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("streamersimple.txt");

    @Override
    public void onInitializeClient() {
        load();
        KeyMapping key = KeyMappingHelper.registerKeyMapping(
                new KeyMapping("Streamer menu", InputConstants.KEY_RSHIFT, KeyMapping.Category.MISC));
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            while (key.consumeClick()) mc.gui.setScreen(new Menu());
            tick();
        });
        ClientReceiveMessageEvents.GAME.register((msg, overlay) -> { if (!overlay) money(msg.getString()); });
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("streamersimple", "hud"), (g, delta) -> {
            int y = 6;
            for (String line : lines()) {
                g.text(Minecraft.getInstance().font, line, 6, y, 0xFFFFFFFF, true);
                y += 11;
            }
        });
    }

    // Change these two patterns if DonutSMP words its payment messages differently.
    static final Pattern GOT = Pattern.compile("^\\S+ paid you \\$([\\d.,]+[KMBkmb]?)");
    static final Pattern SENT = Pattern.compile("^You paid \\S+ \\$([\\d.,]+[KMBkmb]?)");

    static void money(String raw) {
        String s = raw.replaceAll("§.", "").trim();
        Matcher got = GOT.matcher(s), sent = SENT.matcher(s);
        if (got.find()) earned += amount(got.group(1));
        else if (sent.find()) spent += amount(sent.group(1));
        else return;
        save();
    }

    static double amount(String s) {
        s = s.trim().replace(",", "").replace("$", "").toUpperCase(Locale.ROOT);
        if (!s.matches("\\d+(\\.\\d+)?[KMB]?\\.?")) return 0;
        if (s.endsWith(".")) s = s.substring(0, s.length() - 1);
        int i = "KMB".indexOf(s.charAt(s.length() - 1));
        if (i >= 0) s = s.substring(0, s.length() - 1);
        return Double.parseDouble(s) * Math.pow(1000, i + 1);
    }

    static String fmt(double v) {
        String[] unit = {"", "K", "M", "B"};
        double a = Math.abs(v);
        int i = 0;
        while (a >= 1000 && i < 3) { a /= 1000; i++; }
        return (v < 0 ? "-$" : "$") + new java.text.DecimalFormat("0.##").format(a) + unit[i];
    }

    static void start(Game g) {
        game = g;
        players.clear();
        result = "";
        bid = 0;
        bidder = null;
        nextStep = 0;
        end = System.currentTimeMillis() + seconds * 1000L;
        if (g == Game.GUESS) { answer = 1 + RANDOM.nextInt(100); question = "Guess a number 1-100"; }
        if (g == Game.MATH) {
            int a = 6 + RANDOM.nextInt(20), b = 3 + RANDOM.nextInt(10), c = 1 + RANDOM.nextInt(50);
            answer = a * b + c;
            question = "First to solve: " + a + " x " + b + " + " + c;
        }
    }

    static void chat(String user, String text) {
        String[] w = text.trim().split("\\s+");
        if ((game == Game.WHEEL || game == Game.LAST || game.ordinal() >= Game.BALLOON.ordinal()) && nextStep == 0 && w.length == 2
                && w[0].equalsIgnoreCase("!join") && !players.contains(w[1])) players.add(w[1]);
        if ((game == Game.GUESS || game == Game.MATH) && text.trim().equals(String.valueOf(answer))) finish(user);
        if (game == Game.AUCTION && w.length == 2 && w[0].equalsIgnoreCase("!bid") && amount(w[1]) > bid) {
            bid = amount(w[1]);
            bidder = user;
            end = Math.max(end, System.currentTimeMillis() + 10_000);
        }
    }

    static void finish(String winner) {
        if (game == Game.AUCTION) result = winner == null ? "No bids" : "SOLD to " + winner + " for " + fmt(bid);
        else result = winner == null ? "No winner" : "WINNER: " + winner + " (" + prize + ")";
        if (winner != null && game != Game.AUCTION) {
            recent.add(0, winner);
            if (recent.size() > 3) recent.remove(3);
        }
        game = Game.NONE;
        var p = Minecraft.getInstance().player;
        if (p != null) {
            p.playSound(SoundEvents.PLAYER_LEVELUP, 1f, 1f);
            p.sendSystemMessage(Component.literal("§6" + result));
        }
    }

    static void tick() {
        String today = LocalDate.now().toString();
        if (!today.equals(day)) { day = today; earned = spent = tax = 0; save(); }
        long now = System.currentTimeMillis();
        if (game == Game.NONE || now < end) return;
        switch (game) {
            case AUCTION -> finish(bidder);
            case GUESS, MATH -> { String a = String.valueOf(answer); finish(null); result += ", answer was " + a; }
            case WHEEL -> {
                if (nextStep == 0) nextStep = now + 5000;
                else if (now >= nextStep) finish(players.isEmpty() ? null : players.get(RANDOM.nextInt(players.size())));
            }
            case LAST -> {
                if (players.size() <= 1) finish(players.isEmpty() ? null : players.get(0));
                else if (now >= nextStep) {
                    result = players.remove(RANDOM.nextInt(players.size())) + " is OUT!";
                    nextStep = now + Math.max(300, Math.min(2000, 30_000 / players.size()));
                }
            }
            case BALLOON, HOLD, RACE, DUCK, ROCKET, LAVA, BOMB, CHESTS -> {
                if (players.isEmpty()) { finish(null); return; }
                // shuffle first, so the winner (index 0) is a fair pick from everyone who joined
                List<String> order = new ArrayList<>(players);
                Collections.shuffle(order);
                Minecraft.getInstance().gui.setScreen(new Show(game, order.subList(0, Math.min(8, order.size()))));
                game = Game.NONE;
            }
            default -> { }
        }
    }

    static String left(long t) {
        long s = Math.max(0, (t - System.currentTimeMillis()) / 1000);
        return String.format("%d:%02d", s / 60, s % 60);
    }

    static List<String> lines() {
        List<String> out = new ArrayList<>();
        out.add("§aProfit today: " + fmt(earned - spent - tax));
        out.add("§cTaxes lost: " + fmt(tax));
        switch (game) {
            case WHEEL, LAST, BALLOON, HOLD, RACE, DUCK, ROCKET, LAVA, BOMB, CHESTS -> {
                out.add("§eType !join YourMinecraftName  (" + players.size() + " in) " + left(end));
                if (game == Game.WHEEL && nextStep != 0 && !players.isEmpty())
                    out.add("§6§lSPINNING: " + players.get((int) (System.currentTimeMillis() / 120 % players.size())));
            }
            case GUESS, MATH -> out.add("§e" + question + "  " + left(end));
            case AUCTION -> out.add("§bAuction " + prize + ": " + (bidder == null ? "type !bid 1m" : bidder + " " + fmt(bid)) + "  " + left(end));
            default -> { }
        }
        if (!result.isEmpty()) out.add("§6" + result);
        if (!recent.isEmpty()) out.add("§7Recent winners: " + String.join(", ", recent));
        if (timerEnd > System.currentTimeMillis()) out.add("§dTimer " + left(timerEnd));
        return out;
    }

    static void connect() {
        if (twitch != null) twitch.abort();
        if (!channel.matches("\\w{2,25}")) return;
        HttpClient.newHttpClient().newWebSocketBuilder().buildAsync(URI.create("wss://irc-ws.chat.twitch.tv:443"), new WebSocket.Listener() {
            final StringBuilder buffer = new StringBuilder();
            @Override
            public CompletionStage<?> onText(WebSocket ws, CharSequence data, boolean last) {
                buffer.append(data);
                if (last) {
                    for (String line : buffer.toString().split("\r\n")) {
                        if (line.startsWith("PING")) ws.sendText("PONG :tmi.twitch.tv", true);
                        int bang = line.indexOf('!'), msg = line.indexOf(" PRIVMSG #");
                        int colon = msg < 0 ? -1 : line.indexOf(" :", msg);
                        if (bang > 1 && colon > 0) {
                            String user = line.substring(1, bang), text = line.substring(colon + 2);
                            Minecraft.getInstance().execute(() -> chat(user, text));
                        }
                    }
                    buffer.setLength(0);
                }
                ws.request(1);
                return null;
            }
        }).thenAccept(ws -> {
            twitch = ws;
            ws.sendText("NICK justinfan" + (10000 + RANDOM.nextInt(80000)), true)
              .thenCompose(w -> w.sendText("JOIN #" + channel.toLowerCase(Locale.ROOT), true));
            Minecraft.getInstance().execute(() -> result = "Twitch connected: " + channel);
        }).exceptionally(e -> { Minecraft.getInstance().execute(() -> result = "Twitch failed"); return null; });
    }

    static void save() {
        try { Files.writeString(FILE, String.join("\n", channel, day, "" + earned, "" + spent, "" + tax)); }
        catch (Exception e) { System.err.println("streamersimple: " + e); }
    }

    static void load() {
        try {
            List<String> l = Files.readAllLines(FILE);
            channel = l.get(0);
            if (l.get(1).equals(day)) {
                earned = Double.parseDouble(l.get(2));
                spent = Double.parseDouble(l.get(3));
                tax = Double.parseDouble(l.get(4));
            }
        } catch (Exception e) { /* first launch */ }
    }

    static class Menu extends Screen {
        private EditBox chan, prizeBox, secs, taxBox;

        Menu() { super(Component.literal("Streamer menu")); }

        @Override
        protected void init() {
            chan = box(0, "Twitch channel", channel);
            prizeBox = box(1, "Prize or item", prize);
            secs = box(2, "Seconds", "" + seconds);
            taxBox = box(3, "Tax paid (like 50k)", "");
            button(4, 0, "Connect Twitch", () -> { channel = chan.getValue().trim(); save(); connect(); });
            button(4, 1, "Add tax", () -> { tax += amount(taxBox.getValue()); save(); });
            button(4, 2, "Timer", () -> { read(); timerEnd = System.currentTimeMillis() + seconds * 1000L; onClose(); });
            button(5, 0, "Spin Wheel", () -> play(Game.WHEEL));
            button(5, 1, "Last Standing", () -> play(Game.LAST));
            button(5, 2, "Number Guess", () -> play(Game.GUESS));
            button(6, 0, "Math Race", () -> play(Game.MATH));
            button(6, 1, "Auction", () -> play(Game.AUCTION));
            button(6, 2, "Balloon Pop", () -> play(Game.BALLOON));
            button(7, 0, "Balloon Hold", () -> play(Game.HOLD));
            button(7, 1, "Horse Race", () -> play(Game.RACE));
            button(7, 2, "Duck Race", () -> play(Game.DUCK));
            button(8, 0, "Rocket Race", () -> play(Game.ROCKET));
            button(8, 1, "Floor is Lava", () -> play(Game.LAVA));
            button(8, 2, "Bomb Pass", () -> play(Game.BOMB));
            button(9, 0, "Treasure Chests", () -> play(Game.CHESTS));
            button(9, 1, "Stop all", () -> { game = Game.NONE; result = ""; timerEnd = 0; onClose(); });
        }

        private EditBox box(int row, String label, String value) {
            EditBox b = new EditBox(font, width / 2 - 100, 4 + row * 22, 200, 20, Component.literal(label));
            b.setHint(Component.literal(label));
            b.setValue(value);
            return addRenderableWidget(b);
        }

        private void button(int row, int col, String label, Runnable action) {
            addRenderableWidget(Button.builder(Component.literal(label), b -> action.run())
                    .bounds(width / 2 - 151 + col * 102, 4 + row * 22, 98, 20).build());
        }

        private void read() {
            prize = prizeBox.getValue();
            try { seconds = Math.max(5, Integer.parseInt(secs.getValue().trim())); }
            catch (NumberFormatException e) { seconds = 60; }
        }

        private void play(Game g) { read(); start(g); onClose(); }

        @Override
        public boolean isPauseScreen() { return false; }
    }

    /** The cutscene: 3s countdown, 10s of action, then the winner. */
    static class Show extends Screen {
        private final Game type;
        private final List<String> ranked, lanes;
        private final long began = System.currentTimeMillis();
        private boolean done;
        private static final int[] COLORS = {0xFFE74C3C, 0xFF3498DB, 0xFF2ECC71, 0xFFF1C40F,
                0xFF9B59B6, 0xFFE67E22, 0xFF1ABC9C, 0xFFFF79C6};

        Show(Game type, List<String> finalists) {
            super(Component.literal("Minigame"));
            this.type = type;
            ranked = new ArrayList<>(finalists);
            lanes = new ArrayList<>(finalists);
            Collections.shuffle(lanes);
        }

        @Override
        public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
            double t = (System.currentTimeMillis() - began) / 1000.0 - 3;
            double x = Math.max(0, Math.min(10, t));
            int n = lanes.size();
            g.fill(0, 0, width, height, switch (type) {
                case RACE -> 0xFF2E7D32; case DUCK -> 0xFF1565C0; case ROCKET -> 0xFF0B0B2A;
                case LAVA -> 0xFF3B1F1F; case CHESTS -> 0xFF4E342E; default -> 0xFF87CEEB; });
            for (int i = 0; i < n; i++) {
                int rank = ranked.indexOf(lanes.get(i)), color = COLORS[i];
                String name = lanes.get(i);
                if (type == Game.ROCKET) {
                    double q = x / (10 + rank * 0.35);
                    int cx = (i * 2 + 1) * width / (n * 2);
                    int y = height - 60 - (int) (q * (height - 110));
                    g.fill(cx - 2, y - 8, cx + 2, y, 0xFFFFFFFF);
                    g.fill(cx - 5, y, cx + 5, y + 18, color);
                    g.fill(cx - 9, y + 12, cx + 9, y + 18, color);
                    if (t > 0 && t < 10) g.fill(cx - 3, y + 18, cx + 3, y + 24 + (int) (x * 30) % 7, 0xFFFF9800);
                    g.centeredText(font, name, cx, height - 36 + (i % 2) * 11, 0xFFFFFFFF);
                } else if (type == Game.DUCK) {
                    int y = 34 + i * (height - 68) / n;
                    double q = x / (10 + rank * 0.35);
                    int hx = 10 + (int) ((q + 0.04 * Math.sin(x * 4 + i) * (1 - q)) * (width - 70));
                    int bob = (int) (Math.sin(x * 8 + i) * 2);
                    g.fill(width - 32, y - 4, width - 29, y + 16, 0xFFFFFFFF);
                    g.fill(hx, y + 5 + bob, hx + 18, y + 14 + bob, 0xFFFFEB3B);
                    g.fill(hx + 11, y - 1 + bob, hx + 20, y + 7 + bob, 0xFFFFEB3B);
                    g.fill(hx + 20, y + 2 + bob, hx + 25, y + 5 + bob, 0xFFFF9800);
                    g.fill(hx + 3, y + 7 + bob, hx + 11, y + 11 + bob, color);
                    g.text(font, name, hx, y - 12, 0xFFFFFFFF, true);
                } else if (type == Game.RACE) {
                    int y = 34 + i * (height - 68) / n;
                    double q = x / (10 + rank * 0.35);
                    double pos = q + 0.04 * Math.sin(x * 3 + i * 2) * (1 - q);
                    int hx = 10 + (int) (Math.max(0, pos) * (width - 70));
                    int hop = t > 0 && t < 10 ? (int) (Math.abs(Math.sin(x * 14 + i)) * 4) : 0;
                    g.fill(width - 32, y - 4, width - 29, y + 18, 0xFFFFFFFF);
                    g.fill(hx, y + 4 - hop, hx + 22, y + 12 - hop, 0xFF8B5A2B);
                    g.fill(hx + 18, y - 2 - hop, hx + 28, y + 6 - hop, 0xFF8B5A2B);
                    g.fill(hx + 7, y - 2 - hop, hx + 14, y + 4 - hop, color);
                    for (int leg = 0; leg < 4; leg++) g.fill(hx + 2 + leg * 6, y + 12 - hop, hx + 4 + leg * 6, y + 17, 0xFF5D3A1A);
                    g.text(font, name, hx, y - 12, 0xFFFFFFFF, true);
                } else {
                    int cx = (i * 2 + 1) * width / (n * 2);
                    double out = rank == 0 ? 99 : 10 - (rank - 1) * 8.0 / Math.max(1, n - 1);
                    boolean gone = t >= out;
                    int r = type == Game.BALLOON ? 8 + (int) (x * 1.2) : 13;
                    int cy = height / 2 - 20 + (int) (Math.sin(x * 2 + i) * 5);
                    int feet = height / 2 + 45;
                    if (type == Game.LAVA) {
                        int py = height / 2 + (gone ? (int) Math.min(40, (t - out) * 90) : -(int) (Math.abs(Math.sin(x * 4 + i)) * 12));
                        g.fill(cx - 5, py - 14, cx + 5, py + 6, color);
                        g.fill(cx - 4, py - 22, cx + 4, py - 15, 0xFFFFCC99);
                        if (!gone) g.fill(cx - 12, height / 2 + 7, cx + 12, height / 2 + 14, 0xFF9E9E9E);
                        g.fill(cx - width / (n * 2), height / 2 + 36, cx + width / (n * 2) + 1, height / 2 + 50, 0xFFFF5722);
                    } else if (type == Game.BOMB) {
                        if (gone) g.centeredText(font, "BOOM!", cx, height / 2, 0xFFFF0000);
                        else {
                            g.fill(cx - 6, height / 2, cx + 6, height / 2 + 30, color);
                            g.fill(cx - 5, height / 2 - 11, cx + 5, height / 2 - 1, 0xFFFFCC99);
                        }
                    } else if (type == Game.CHESTS) {
                        int py = height / 2;
                        g.fill(cx - 14, py, cx + 14, py + 20, 0xFFA1672C);
                        g.fill(cx - 14, py - (gone ? 16 : 8), cx + 14, py - (gone ? 11 : 0), color);
                        g.fill(cx - 2, py + 2, cx + 2, py + 8, 0xFFFFD700);
                        if (gone) g.centeredText(font, "empty", cx, py - 28, 0xFFFFFFFF);
                        else if (rank == 0 && t >= 10) g.centeredText(font, "GOLD!", cx, py - 28, 0xFFFFD700);
                    } else if (type == Game.HOLD) {
                        feet += gone ? (int) ((t - out) * (t - out) * 250) : (int) (Math.sin(x * 2 + i) * 5);
                        g.fill(cx - 4, feet - 20, cx + 4, feet, color);
                        g.fill(cx - 3, feet - 27, cx + 3, feet - 21, 0xFFFFCC99);
                    }
                    if (type == Game.BALLOON && !gone || type == Game.HOLD) {
                        for (int dy = -r; dy <= r; dy++) {
                            int w = (int) Math.sqrt(r * r - dy * dy);
                            g.fill(cx - w, cy + dy, cx + w, cy + dy + 1, color);
                        }
                        g.fill(cx, cy + r, cx + 1, cy + r + 18, 0xFFFFFFFF);
                    } else if (type == Game.BALLOON) g.centeredText(font, "POP!", cx, cy, 0xFFFF0000);
                    g.centeredText(font, name, cx, height / 2 + 55 + (i % 2) * 11, gone ? 0xFF777777 : 0xFFFFFFFF);
                }
            }
            if (type == Game.BOMB && t >= 0 && t < 10) {
                List<Integer> alive = new ArrayList<>();
                for (int i = 0; i < n; i++) {
                    int rank = ranked.indexOf(lanes.get(i));
                    if (rank == 0 || t < 10 - (rank - 1) * 8.0 / Math.max(1, n - 1)) alive.add(i);
                }
                int holder = alive.get((int) (t * 4) % alive.size());
                int bx = (holder * 2 + 1) * width / (n * 2);
                g.fill(bx - 7, height / 2 - 32, bx + 7, height / 2 - 18, 0xFF111111);
                g.fill(bx, height / 2 - 38, bx + 2, height / 2 - 32, 0xFFFF9800);
            }
            // cinema bars slide in
            int bar = (int) Math.min(24, (t + 3) * 40);
            g.fill(0, 0, width, bar, 0xFF000000);
            g.fill(0, height - bar, width, height, 0xFF000000);
            String title = switch (type) {
                case BALLOON -> "LAST TO POP"; case HOLD -> "HOLD THE BALLOON"; case RACE -> "HORSE RACE";
                case DUCK -> "DUCK RACE"; case ROCKET -> "ROCKET RACE"; case LAVA -> "FLOOR IS LAVA";
                case BOMB -> "BOMB PASS"; default -> "TREASURE CHESTS"; };
            g.centeredText(font, title + " for " + prize, width / 2, 8, 0xFFFFFFFF);
            if (t < 0) g.centeredText(font, "Starting in " + (int) Math.ceil(-t), width / 2, height / 2 - 60, 0xFF000000);
            if (t >= 10.5) {
                for (int i = 0; i < 80; i++) {
                    int px = (i * 97) % width, py = (int) ((t * (40 + i % 30) + i * 37) % height);
                    g.fill(px, py, px + 3, py + 3, COLORS[i % 8]);
                }
                g.fill(width / 2 - 110, 34, width / 2 + 110, 58, 0xDD000000);
                g.centeredText(font, "WINNER: " + ranked.get(0), width / 2, 42, 0xFFFFD700);
                reveal();
                g.centeredText(font, "Press Esc to close", width / 2, height - 16, 0xFFAAAAAA);
            }
        }

        private void reveal() {
            if (!done) { done = true; finish(ranked.get(0)); }
        }

        // closing early still announces the winner
        @Override
        public void removed() { reveal(); }

        @Override
        public boolean isPauseScreen() { return false; }
    }
}
