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
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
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
    static int joinMode = 0, hudPos = 0; // joinMode: 0 pay, 1 Twitch, 2 both
    static double price = 1;
    static String lastPay = "none yet", lastRaw = "";
    static boolean lastOverlay;
    static long lastAt;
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
        ClientReceiveMessageEvents.GAME.register((msg, overlay) -> {
            String raw = msg.getString();
            // the same text on chat and action bar at once is one payment
            if (raw.equals(lastRaw) && overlay != lastOverlay && System.currentTimeMillis() - lastAt < 2000) return;
            lastRaw = raw; lastOverlay = overlay; lastAt = System.currentTimeMillis();
            money(raw);
        });
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("streamersimple", "hud"), (g, delta) -> {
            Minecraft mc = Minecraft.getInstance();
            double profit = earned - spent - tax;
            int x = hudPos == 1 ? g.guiWidth() - 116 : hudPos == 3 ? g.guiWidth() / 2 - 55 : 6;
            int y = hudPos == 2 ? g.guiHeight() - 110 : hudPos == 3 ? 6 : g.guiHeight() / 3;
            card(g, x, y, "PROFIT OF THE DAY", (profit >= 0 ? "+" : "") + fmt(profit), profit >= 0 ? 0xFF55FF55 : 0xFFFF5555);
            card(g, x, y + 38, "TAXES LOST", "-" + fmt(tax), 0xFFFF5555);
            int ly = y + 78;
            for (String line : lines()) {
                g.text(mc.font, line, x, ly, 0xFFFFFFFF, true);
                ly += 11;
            }
        });
    }

    static void card(GuiGraphicsExtractor g, int x, int y, String title, String value, int color) {
        var font = Minecraft.getInstance().font;
        int w = Math.max(110, font.width(value) * 2 + 16);
        g.fill(x, y, x + w, y + 34, 0xC0101018);
        g.fill(x, y, x + 3, y + 34, color);
        g.text(font, title, x + 9, y + 4, 0xFFAAAAAA, true);
        g.pose().pushMatrix();
        g.pose().translate(x + 9, y + 15);
        g.pose().scale(2, 2);
        g.text(font, value, 0, 0, color, true);
        g.pose().popMatrix();
    }

    // [^:] stops players from faking a payment by typing it in chat.
    static final Pattern GOT = Pattern.compile("^[^:»]*?([.]?\\w{3,16}) paid you \\$ ?([\\d.,]+[KMBT]?)", Pattern.CASE_INSENSITIVE);
    static final Pattern SENT = Pattern.compile("^[^:»]*?You paid [.]?\\w{3,16} \\$ ?([\\d.,]+[KMBT]?)", Pattern.CASE_INSENSITIVE);

    static void money(String raw) {
        String s = raw.replaceAll("§.", "").trim();
        if (s.contains("paid") || s.contains("$")) lastPay = s;
        Matcher got = GOT.matcher(s), sent = SENT.matcher(s);
        if (got.find()) {
            double v = amount(got.group(2));
            earned += v;
            if (joinMode != 1 && collecting() && Math.abs(v - price) < 0.001) join(got.group(1));
        } else if (sent.find()) spent += amount(sent.group(1));
        else return;
        save();
    }

    static boolean collecting() {
        return (game == Game.WHEEL || game == Game.LAST || game.ordinal() >= Game.BALLOON.ordinal()) && nextStep == 0;
    }

    static void join(String name) {
        if (!players.contains(name)) players.add(name);
    }

    static double amount(String s) {
        s = s.trim().replace(",", "").replace("$", "").toUpperCase(Locale.ROOT);
        if (!s.matches("\\d+(\\.\\d+)?[KMBT]?\\.?")) return 0;
        if (s.endsWith(".")) s = s.substring(0, s.length() - 1);
        int i = "KMBT".indexOf(s.charAt(s.length() - 1));
        if (i >= 0) s = s.substring(0, s.length() - 1);
        return Double.parseDouble(s) * Math.pow(1000, i + 1);
    }

    static String fmt(double v) {
        String[] unit = {"", "K", "M", "B", "T"};
        double a = Math.abs(v);
        int i = 0;
        while (a >= 1000 && i < 4) { a /= 1000; i++; }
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
        if (joinMode != 0 && collecting() && w.length == 2 && w[0].equalsIgnoreCase("!join")) join(w[1]);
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
        switch (game) {
            case WHEEL, LAST, BALLOON, HOLD, RACE, DUCK, ROCKET, LAVA, BOMB, CHESTS -> {
                String how = "/pay " + Minecraft.getInstance().getUser().getName() + " " + fmt(price).substring(1);
                if (joinMode == 1) how = "!join YourName in Twitch chat";
                if (joinMode == 2) how += " or !join YourName";
                out.add("§eEnter: " + how);
                out.add("§e" + players.size() + " joined  " + left(end));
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
        try { Files.writeString(FILE, String.join("\n", channel, day, "" + earned, "" + spent, "" + tax, "" + joinMode, "" + price, "" + hudPos)); }
        catch (Exception e) { System.err.println("streamersimple: " + e); }
    }

    static void load() {
        try {
            List<String> l = Files.readAllLines(FILE);
            channel = l.get(0);
            if (l.size() > 7) {
                joinMode = Integer.parseInt(l.get(5));
                price = Double.parseDouble(l.get(6));
                hudPos = Integer.parseInt(l.get(7));
            }
            if (l.get(1).equals(day)) {
                earned = Double.parseDouble(l.get(2));
                spent = Double.parseDouble(l.get(3));
                tax = Double.parseDouble(l.get(4));
            }
        } catch (Exception e) { /* first launch */ }
    }

    record Btn(int x, int y, int w, String label, int color, Runnable action) {
        boolean over(double mx, double my) { return mx >= x && mx < x + w && my >= y && my < y + 18; }
    }

    static class Menu extends Screen {
        private static int tab = 0;
        private static final String[] TABS = {"Games", "Auction", "Entry", "Money", "Twitch"};
        private static final int GOLD = 0xFFFFC233, DARK = 0xFF2A2A38, GREEN = 0xFF1F6F43, RED = 0xFF7A2630;
        private final List<Btn> buttons = new ArrayList<>();
        private EditBox first, second;
        private String firstLabel = "", secondLabel = "";
        private int px, py;

        Menu() { super(Component.literal("Streamer menu")); }

        @Override
        protected void init() {
            buttons.clear();
            first = second = null;
            px = width / 2 - 180;
            py = height / 2 - 116;
            for (int i = 0; i < TABS.length; i++) {
                int t = i;
                buttons.add(new Btn(px + 6, py + 28 + i * 22, 80, TABS[i], t == tab ? 0xFF8A6A12 : DARK,
                        () -> { read(); tab = t; rebuildWidgets(); }));
            }
            buttons.add(new Btn(px + 300, py + 4, 54, "Close", RED, this::onClose));
            int cx = px + 98;
            if (tab == 0) {
                fields("Prize", prize, "Seconds", "" + seconds);
                String[] names = {"Spin Wheel", "Last Standing", "Balloon Pop", "Balloon Hold", "Horse Race", "Duck Race",
                        "Rocket Race", "Floor is Lava", "Bomb Pass", "Treasure Chests", "Guess (Twitch)", "Math (Twitch)"};
                Game[] games = {Game.WHEEL, Game.LAST, Game.BALLOON, Game.HOLD, Game.RACE, Game.DUCK,
                        Game.ROCKET, Game.LAVA, Game.BOMB, Game.CHESTS, Game.GUESS, Game.MATH};
                for (int i = 0; i < games.length; i++) {
                    Game g = games[i];
                    buttons.add(new Btn(cx + i % 2 * 129, py + 76 + i / 2 * 21, 125, names[i], DARK, () -> play(g)));
                }
                buttons.add(new Btn(cx, py + 206, 254, "Stop all", RED, () -> { game = Game.NONE; result = ""; timerEnd = 0; onClose(); }));
            } else if (tab == 1) {
                fields("Item", prize, "Seconds", "" + seconds);
                buttons.add(new Btn(cx, py + 76, 254, "Start auction (Twitch !bid)", GREEN, () -> play(Game.AUCTION)));
                buttons.add(new Btn(cx, py + 98, 254, "Start timer", DARK, () -> { read(); timerEnd = System.currentTimeMillis() + seconds * 1000L; onClose(); }));
            } else if (tab == 2) {
                fields("Price", fmt(price).substring(1), null, null);
                String[] modes = {"Pay me", "Twitch chat", "Pay or Twitch"};
                buttons.add(new Btn(cx, py + 76, 254, "Join by: " + modes[joinMode], GREEN, () -> { read(); joinMode = (joinMode + 1) % 3; save(); rebuildWidgets(); }));
                buttons.add(new Btn(cx, py + 98, 254, "Save price", DARK, () -> { read(); rebuildWidgets(); }));
            } else if (tab == 3) {
                fields("Tax", "", null, null);
                buttons.add(new Btn(cx, py + 76, 254, "Add tax", GREEN, () -> { tax += amount(first.getValue()); save(); first.setValue(""); }));
                buttons.add(new Btn(cx, py + 98, 254, "Move profit boxes", DARK, () -> { hudPos = (hudPos + 1) % 4; save(); }));
                buttons.add(new Btn(cx, py + 120, 254, "Reset today", RED, () -> { earned = spent = tax = 0; save(); }));
            } else {
                fields("Channel", channel, null, null);
                buttons.add(new Btn(cx, py + 76, 254, "Connect Twitch", 0xFF5B3A99, () -> { read(); connect(); }));
            }
        }

        private void fields(String a, String av, String b, String bv) {
            firstLabel = a;
            first = box(28, a, av);
            secondLabel = b == null ? "" : b;
            if (b != null) second = box(50, b, bv);
        }

        private EditBox box(int dy, String label, String value) {
            EditBox e = new EditBox(font, px + 150, py + dy, 202, 18, Component.literal(label));
            e.setValue(value);
            return addRenderableWidget(e);
        }

        private void read() {
            if (tab <= 1) {
                prize = first.getValue();
                try { seconds = Math.max(5, Integer.parseInt(second.getValue().trim())); }
                catch (NumberFormatException e) { seconds = 60; }
            } else if (tab == 2) {
                double v = amount(first.getValue());
                if (v > 0) price = v;
                save();
            } else if (tab == 4) {
                channel = first.getValue().trim();
                save();
            }
        }

        private void play(Game g) { read(); start(g); onClose(); }

        @Override
        public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
            g.fill(px - 2, py - 2, px + 362, py + 234, GOLD);
            g.fill(px, py, px + 360, py + 232, 0xF2161620);
            g.fill(px + 92, py + 24, px + 93, py + 228, GOLD);
            g.text(font, "TURTLE DROPZ", px + 8, py + 9, GOLD, true);
            g.text(font, firstLabel, px + 98, py + 33, 0xFFFFFFFF, true);
            g.text(font, secondLabel, px + 98, py + 55, 0xFFFFFFFF, true);
            if (tab == 3) {
                g.text(font, "Last payment message seen:", px + 98, py + 150, 0xFFAAAAAA, true);
                g.text(font, font.plainSubstrByWidth(lastPay, 254), px + 98, py + 163, 0xFFFFFFFF, true);
            }
            for (Btn b : buttons) {
                g.fill(b.x(), b.y(), b.x() + b.w(), b.y() + 18, b.color());
                if (b.over(mouseX, mouseY)) g.fill(b.x(), b.y(), b.x() + b.w(), b.y() + 18, 0x40FFFFFF);
                g.centeredText(font, b.label(), b.x() + b.w() / 2, b.y() + 5, 0xFFFFFFFF);
            }
            super.extractRenderState(g, mouseX, mouseY, delta);
        }

        @Override
        public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
            for (Btn b : new ArrayList<>(buttons))
                if (b.over(event.x(), event.y())) { b.action().run(); return true; }
            return super.mouseClicked(event, doubleClick);
        }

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
