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
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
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

    static final Random RANDOM = new Random();
    static Game game = Game.NONE;
    static final List<String> players = new ArrayList<>(), seen = new ArrayList<>();
    static final Map<String, Double> payers = new HashMap<>();
    static String prize = "10m", question = "", status = "", bidder, channel = "", day = LocalDate.now().toString();
    static int answer, entrySeconds = 60, gameSeconds = 10, maxEntries = 0, joinMode = 0;
    static long end, timerEnd, timerTotal, nextStep, lastAt, resetAsked;
    static double bid, earned, spent, tax, price = 1, taxPercent = 2, hideUnder = 0;
    static boolean paused, lastOverlay;
    static String lastRaw = "";
    static WebSocket twitch;
    static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("streamersimple.properties");
    // screen boxes: profit, taxes, minigame, timer, top payers (positions are fractions of the screen)
    static final String[] BOXES = {"Profit", "Taxes", "Minigame", "Timer", "Top payers"};
    static final float[] bx = {0.01f, 0.01f, 0.01f, 0.45f, 0.8f}, by = {0.3f, 0.45f, 0.6f, 0.03f, 0.3f};
    static final boolean[] shown = {true, true, true, true, false};
    static final int[] bw = new int[5], bh = new int[5];

    @Override
    public void onInitializeClient() {
        load();
        KeyMapping menu = key("Streamer menu", InputConstants.KEY_RSHIFT);
        KeyMapping reset = key("Reset profit (press twice)", InputConstants.UNKNOWN.getValue());
        KeyMapping pause = key("Pause profit counter", InputConstants.UNKNOWN.getValue());
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            while (menu.consumeClick()) mc.gui.setScreen(new Menu());
            while (pause.consumeClick()) togglePause();
            while (reset.consumeClick()) {
                if (System.currentTimeMillis() - resetAsked < 2000) { resetMoney(); resetAsked = 0; say("§eProfit and taxes reset"); }
                else { resetAsked = System.currentTimeMillis(); say("§ePress again to reset profit"); }
            }
            tick();
        });
        ClientReceiveMessageEvents.ALLOW_GAME.register((msg, overlay) -> {
            String raw = msg.getString();
            // the same text on chat and action bar at once is one payment
            boolean repeat = raw.equals(lastRaw) && overlay != lastOverlay && System.currentTimeMillis() - lastAt < 2000;
            lastRaw = raw; lastOverlay = overlay; lastAt = System.currentTimeMillis();
            if (!repeat) money(raw);
            Matcher m = GOT.matcher(raw.replaceAll("§.", "").trim());
            return !(m.find() && amount(m.group(2)) < hideUnder);
        });
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("streamersimple", "hud"), (g, delta) -> {
            if (Minecraft.getInstance().gui.screen() instanceof Editor) return;
            for (int i = 0; i < BOXES.length; i++) if (shown[i]) box(g, i, false);
        });
    }

    static KeyMapping key(String name, int code) {
        return KeyMappingHelper.registerKeyMapping(new KeyMapping(name, code, KeyMapping.Category.MISC));
    }

    static void box(GuiGraphicsExtractor g, int i, boolean editing) {
        var font = Minecraft.getInstance().font;
        List<String> rows = new ArrayList<>();
        String title, value = null;
        int color;
        float progress = -1;
        double profit = earned - spent - tax;
        long now = System.currentTimeMillis();
        if (i == 0) {
            title = paused ? "PROFIT (PAUSED)" : "PROFIT OF THE DAY";
            value = (profit >= 0 ? "+" : "") + fmt(profit);
            color = profit >= 0 ? 0xFF55FF55 : 0xFFFF5555;
        } else if (i == 1) {
            title = "TAXES LOST"; value = "-" + fmt(tax); color = 0xFFFF5555;
        } else if (i == 2) {
            rows.addAll(lines());
            if (rows.isEmpty() && !editing) return;
            title = "MINIGAME"; color = 0xFFFFC233;
            if (game != Game.NONE) {
                value = left(end);
                progress = Math.max(0, Math.min(1, (end - now) / (entrySeconds * 1000f)));
            }
        } else if (i == 3) {
            if (timerEnd <= now && !editing) return;
            title = "TIMER"; value = left(timerEnd); color = 0xFF55CCFF;
            progress = timerTotal == 0 ? 0 : Math.max(0, (timerEnd - now) / (float) timerTotal);
        } else {
            title = "TOP PAYERS"; color = 0xFFCC77FF;
            payers.entrySet().stream().sorted((a, b) -> Double.compare(b.getValue(), a.getValue())).limit(5)
                    .forEach(e -> rows.add(e.getKey() + "  " + fmt(e.getValue())));
            if (rows.isEmpty()) rows.add("nobody yet");
        }
        int w = Math.max(110, font.width(title) + 18);
        if (value != null) w = Math.max(w, font.width(value) * 2 + 18);
        for (String row : rows) w = Math.max(w, font.width(row) + 18);
        int h = 17 + (value != null ? 20 : 0) + rows.size() * 11 + (progress >= 0 ? 5 : 0);
        bw[i] = w;
        bh[i] = h;
        int x = Math.max(0, Math.min(g.guiWidth() - w, (int) (bx[i] * g.guiWidth())));
        int y = Math.max(0, Math.min(g.guiHeight() - h, (int) (by[i] * g.guiHeight())));
        g.fillGradient(x, y, x + w, y + h, 0xD01A1A26, 0xD00C0C12);
        g.fill(x, y, x + 3, y + h, color);
        g.text(font, title, x + 9, y + 4, 0xFFAAAAAA, true);
        int ty = y + 15;
        if (value != null) {
            g.pose().pushMatrix();
            g.pose().translate(x + 9, ty);
            g.pose().scale(2, 2);
            g.text(font, value, 0, 0, color, true);
            g.pose().popMatrix();
            ty += 20;
        }
        for (String row : rows) { g.text(font, row, x + 9, ty, 0xFFFFFFFF, true); ty += 11; }
        if (progress >= 0) g.fill(x + 9, ty, x + 9 + (int) ((w - 18) * progress), ty + 2, color);
    }

    // [^:] stops players from faking a payment by typing it in chat.
    static final Pattern GOT = Pattern.compile("^[^:»]*?([.]?\\w{3,16}) paid you \\$ ?([\\d.,]+[KMBT]?)", Pattern.CASE_INSENSITIVE);
    static final Pattern SENT = Pattern.compile("^[^:»]*?You paid [.]?\\w{3,16} \\$ ?([\\d.,]+[KMBT]?)", Pattern.CASE_INSENSITIVE);

    static final String AMT = "\\$ ?([\\d.,]+[KMBT]?)";
    // guessed wording for /ah, /sell, /order and spawner sales
    static final Pattern[] SALES = {
            pattern("^[^:»]*?bought your .+? for " + AMT),
            pattern("^[^:»]*?You (?:sold|delivered) .+?" + AMT),
            pattern("^\\+ ?" + AMT),
            pattern("^[^:»]*?You (?:received|earned|got) " + AMT)};
    static final Pattern BOUGHT = pattern("^[^:»]*?You bought .+? for " + AMT);

    static Pattern pattern(String regex) { return Pattern.compile(regex, Pattern.CASE_INSENSITIVE); }

    static void money(String raw) {
        String s = raw.replaceAll("§.", "").trim();
        if (!s.contains("$")) return;
        seen.add(0, s);
        if (seen.size() > 5) seen.remove(5);
        Matcher got = GOT.matcher(s), sent = SENT.matcher(s), bought = BOUGHT.matcher(s);
        if (got.find()) {
            String name = got.group(1);
            double v = amount(got.group(2));
            if (joinMode != 1 && collecting() && Math.abs(v - price) < 0.001) join(name);
            payers.merge(name, v, Double::sum);
            if (!paused) earned += v;
        } else if (paused) return;
        else if (sent.find()) {
            double v = amount(sent.group(1));
            spent += v;
            tax += v * taxPercent / 100;
        } else if (bought.find()) spent += amount(bought.group(1));
        else for (Pattern p : SALES) {
            Matcher m = p.matcher(s);
            if (m.find()) { earned += amount(m.group(1)); break; }
        }
        save();
    }

    static void togglePause() {
        paused = !paused;
        say(paused ? "§eProfit counter paused" : "§aProfit counter running");
    }

    static void resetMoney() {
        earned = spent = tax = 0;
        payers.clear();
        save();
    }

    static void say(String text) {
        var p = Minecraft.getInstance().player;
        if (p != null) p.sendSystemMessage(Component.literal(text));
    }

    static boolean collecting() {
        return (game == Game.WHEEL || game == Game.LAST || game.ordinal() >= Game.BALLOON.ordinal()) && nextStep == 0;
    }

    static void join(String name) {
        if (players.contains(name) || maxEntries > 0 && players.size() >= maxEntries) return;
        players.add(name);
        // a full list starts the game right away
        if (players.size() == maxEntries) end = System.currentTimeMillis();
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
        status = "";
        bid = 0;
        bidder = null;
        nextStep = 0;
        end = System.currentTimeMillis() + entrySeconds * 1000L;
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
        boolean auction = game == Game.AUCTION;
        game = Game.NONE;
        status = "";
        var p = Minecraft.getInstance().player;
        if (p == null) return;
        p.playSound(SoundEvents.PLAYER_LEVELUP, 1f, 1f);
        if (winner == null) { say("§6GIVEAWAY: §fno winner"); return; }
        String text = auction ? "AUCTION: " + winner + " won " + prize + " for " + fmt(bid)
                : "GIVEAWAY: " + winner + " has won " + prize;
        p.sendSystemMessage(Component.literal("§6§l" + text + " ")
                .append(link("§a[Copy name]", new ClickEvent.CopyToClipboard(winner)))
                .append(link(" §b[Copy message]", new ClickEvent.CopyToClipboard(text)))
                .append(link(" §e[Pay]", new ClickEvent.SuggestCommand("/pay " + winner + " "))));
    }

    static Component link(String label, ClickEvent click) {
        return Component.literal(label).withStyle(st -> st.withClickEvent(click)
                .withHoverEvent(new HoverEvent.ShowText(Component.literal("Click"))));
    }

    static void tick() {
        String today = LocalDate.now().toString();
        if (!today.equals(day)) { day = today; earned = spent = tax = 0; save(); }
        long now = System.currentTimeMillis();
        if (game == Game.NONE || now < end) return;
        switch (game) {
            case AUCTION -> finish(bidder);
            case GUESS, MATH -> { say("§7The answer was " + answer); finish(null); }
            case WHEEL -> {
                if (nextStep == 0) nextStep = now + 5000;
                else if (now >= nextStep) finish(players.isEmpty() ? null : players.get(RANDOM.nextInt(players.size())));
            }
            case LAST -> {
                if (players.size() <= 1) finish(players.isEmpty() ? null : players.get(0));
                else if (now >= nextStep) {
                    status = players.remove(RANDOM.nextInt(players.size())) + " is OUT!";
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
                out.add("§e" + players.size() + (maxEntries > 0 ? "/" + maxEntries : "") + " joined");
                if (game == Game.WHEEL && nextStep != 0 && !players.isEmpty())
                    out.add("§6§lSPINNING: " + players.get((int) (System.currentTimeMillis() / 120 % players.size())));
            }
            case GUESS, MATH -> out.add("§e" + question);
            case AUCTION -> out.add("§bAuction " + prize + ": " + (bidder == null ? "type !bid 1m" : bidder + " " + fmt(bid)));
            default -> { }
        }
        if (game != Game.NONE && !status.isEmpty()) out.add("§7" + status);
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
            Minecraft.getInstance().execute(() -> say("§aTwitch connected: " + channel));
        }).exceptionally(e -> { Minecraft.getInstance().execute(() -> say("§cTwitch failed")); return null; });
    }

    static void save() {
        Properties p = new Properties();
        String[][] values = {{"channel", channel}, {"prize", prize}, {"day", day}, {"earned", "" + earned},
                {"spent", "" + spent}, {"tax", "" + tax}, {"price", "" + price}, {"taxPercent", "" + taxPercent},
                {"hideUnder", "" + hideUnder}, {"entry", "" + entrySeconds}, {"game", "" + gameSeconds},
                {"max", "" + maxEntries}, {"mode", "" + joinMode}};
        for (String[] v : values) p.setProperty(v[0], v[1]);
        for (int i = 0; i < BOXES.length; i++) p.setProperty("box" + i, bx[i] + "," + by[i] + "," + shown[i]);
        try (var out = Files.newBufferedWriter(FILE)) { p.store(out, null); }
        catch (Exception e) { System.err.println("streamersimple: " + e); }
    }

    static double num(Properties p, String key, double fallback) {
        return Double.parseDouble(p.getProperty(key, "" + fallback));
    }

    static void load() {
        Properties p = new Properties();
        try (var in = Files.newBufferedReader(FILE)) {
            p.load(in);
            channel = p.getProperty("channel", "");
            prize = p.getProperty("prize", prize);
            price = num(p, "price", 1);
            taxPercent = num(p, "taxPercent", 2);
            hideUnder = num(p, "hideUnder", 0);
            entrySeconds = (int) num(p, "entry", 60);
            gameSeconds = (int) num(p, "game", 10);
            maxEntries = (int) num(p, "max", 0);
            joinMode = (int) num(p, "mode", 0);
            for (int i = 0; i < BOXES.length; i++) {
                String[] v = p.getProperty("box" + i, bx[i] + "," + by[i] + "," + shown[i]).split(",");
                bx[i] = Float.parseFloat(v[0]);
                by[i] = Float.parseFloat(v[1]);
                shown[i] = Boolean.parseBoolean(v[2]);
            }
            if (day.equals(p.getProperty("day"))) {
                earned = num(p, "earned", 0);
                spent = num(p, "spent", 0);
                tax = num(p, "tax", 0);
            }
        } catch (Exception e) { /* first launch */ }
    }

    record Btn(int x, int y, int w, String label, int color, Runnable action) {
        boolean over(double mx, double my) { return mx >= x && mx < x + w && my >= y && my < y + 18; }
    }

    static class Menu extends Screen {
        private static int tab = 0;
        private static final String[] TABS = {"Games", "Auction", "Entry", "Money", "Screen", "Twitch"};
        private static final int GOLD = 0xFFFFC233, DARK = 0xFF2A2A38, GREEN = 0xFF1F6F43, RED = 0xFF7A2630;
        private final List<Btn> buttons = new ArrayList<>();
        private final List<EditBox> boxes = new ArrayList<>();
        private final List<String> labels = new ArrayList<>();
        private int px, py;

        Menu() { super(Component.literal("Streamer menu")); }

        @Override
        protected void init() {
            buttons.clear();
            boxes.clear();
            labels.clear();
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
                field("Prize", prize);
                String[] names = {"Spin Wheel", "Last Standing", "Balloon Pop", "Balloon Hold", "Horse Race", "Duck Race",
                        "Rocket Race", "Floor is Lava", "Bomb Pass", "Treasure Chests", "Guess (Twitch)", "Math (Twitch)"};
                Game[] games = {Game.WHEEL, Game.LAST, Game.BALLOON, Game.HOLD, Game.RACE, Game.DUCK,
                        Game.ROCKET, Game.LAVA, Game.BOMB, Game.CHESTS, Game.GUESS, Game.MATH};
                for (int i = 0; i < games.length; i++) {
                    Game g = games[i];
                    buttons.add(new Btn(cx + i % 2 * 129, py + 54 + i / 2 * 21, 125, names[i], DARK, () -> play(g)));
                }
                buttons.add(new Btn(cx, py + 186, 254, "Stop all", RED, () -> { game = Game.NONE; timerEnd = 0; onClose(); }));
            } else if (tab == 1) {
                field("Item", prize);
                field("Timer seconds", "" + entrySeconds);
                button(0, "Start auction (Twitch !bid)", GREEN, () -> play(Game.AUCTION));
                button(1, "Start timer", DARK, () -> { read(); timerTotal = entrySeconds * 1000L; timerEnd = System.currentTimeMillis() + timerTotal; onClose(); });
            } else if (tab == 2) {
                field("Entry price", "" + (long) price);
                field("Entry seconds", "" + entrySeconds);
                field("Game seconds", "" + gameSeconds);
                field("Max entries (0=any)", "" + maxEntries);
                String[] modes = {"Pay me", "Twitch chat", "Pay or Twitch"};
                button(0, "Join by: " + modes[joinMode], GREEN, () -> { read(); joinMode = (joinMode + 1) % 3; save(); rebuildWidgets(); });
                button(1, "Save", DARK, () -> { read(); rebuildWidgets(); });
            } else if (tab == 3) {
                field("Tax % when you pay", "" + taxPercent);
                field("Hide payments under", "" + (long) hideUnder);
                buttons.add(new Btn(cx, py + 76, 125, "Save", GREEN, () -> { read(); rebuildWidgets(); }));
                buttons.add(new Btn(cx + 129, py + 76, 125, paused ? "Resume" : "Pause", DARK, () -> { read(); togglePause(); rebuildWidgets(); }));
                buttons.add(new Btn(cx, py + 98, 254, "Reset today", RED, Mod::resetMoney));
            } else if (tab == 4) {
                buttons.add(new Btn(cx, py + 32, 254, "Move / hide screen boxes", GREEN, () -> Minecraft.getInstance().gui.setScreen(new Editor())));
            } else {
                field("Channel", channel);
                button(0, "Connect Twitch", 0xFF5B3A99, () -> { read(); connect(); });
            }
        }

        private void button(int row, String label, int color, Runnable action) {
            buttons.add(new Btn(px + 98, py + 124 + row * 22, 254, label, color, action));
        }

        private void field(String label, String value) {
            EditBox e = new EditBox(font, px + 216, py + 28 + boxes.size() * 22, 136, 18, Component.literal(label));
            e.setMaxLength(64);
            e.setValue(value);
            labels.add(label);
            boxes.add(addRenderableWidget(e));
        }

        private String text(int i) { return boxes.get(i).getValue().trim(); }

        private int whole(int i, int min, int fallback) {
            try { return Math.max(min, Integer.parseInt(text(i))); }
            catch (NumberFormatException e) { return fallback; }
        }

        private void read() {
            if (boxes.isEmpty()) return;
            if (tab == 0) prize = text(0);
            else if (tab == 1) { prize = text(0); entrySeconds = whole(1, 5, entrySeconds); }
            else if (tab == 2) {
                if (amount(text(0)) > 0) price = amount(text(0));
                entrySeconds = whole(1, 5, entrySeconds);
                gameSeconds = whole(2, 3, gameSeconds);
                maxEntries = whole(3, 0, maxEntries);
            } else if (tab == 3) {
                try { taxPercent = Double.parseDouble(text(0)); } catch (NumberFormatException e) { /* keep */ }
                hideUnder = amount(text(1));
            } else if (tab == 5) channel = text(0);
            save();
        }

        private void play(Game g) { read(); start(g); onClose(); }

        @Override
        public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
            g.fill(px - 2, py - 2, px + 362, py + 234, GOLD);
            g.fill(px, py, px + 360, py + 232, 0xF2161620);
            g.fill(px + 92, py + 24, px + 93, py + 228, GOLD);
            g.text(font, "TURTLE DROPZ", px + 8, py + 9, GOLD, true);
            for (int i = 0; i < labels.size(); i++) g.text(font, labels.get(i), px + 98, py + 33 + i * 22, 0xFFFFFFFF, true);
            if (tab == 3) {
                g.text(font, "Last money messages seen:", px + 98, py + 124, 0xFFAAAAAA, true);
                for (int i = 0; i < seen.size(); i++)
                    g.text(font, font.plainSubstrByWidth(seen.get(i), 254), px + 98, py + 138 + i * 12, 0xFFFFFFFF, true);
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

    /** Click a box to pick it up, click again to drop it. The square hides or shows it. */
    static class Editor extends Screen {
        private int held = -1;

        Editor() { super(Component.literal("Edit screen boxes")); }

        private int left(int i) { return Math.max(0, Math.min(width - bw[i], (int) (bx[i] * width))); }
        private int top(int i) { return Math.max(0, Math.min(height - bh[i], (int) (by[i] * height))); }

        @Override
        public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
            if (held >= 0) {
                bx[held] = Math.max(0, mouseX - bw[held] / 2) / (float) width;
                by[held] = Math.max(0, mouseY - 8) / (float) height;
            }
            for (int i = 0; i < BOXES.length; i++) {
                box(g, i, true);
                int x = left(i) + bw[i] - 12, y = top(i) + 2;
                g.fill(x, y, x + 10, y + 10, shown[i] ? 0xFF2ECC71 : 0xFFE74C3C);
                if (!shown[i]) g.text(font, "hidden", left(i) + bw[i] + 3, y, 0xFFE74C3C, true);
            }
            g.centeredText(font, "Click a box to move it. Green/red square = show/hide. Esc = done.", width / 2, height - 20, 0xFFFFFFFF);
        }

        @Override
        public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
            if (held >= 0) { held = -1; return true; }
            for (int i = 0; i < BOXES.length; i++) {
                double dx = event.x() - left(i), dy = event.y() - top(i);
                if (dx < 0 || dy < 0 || dx >= bw[i] || dy >= bh[i]) continue;
                if (dx >= bw[i] - 13 && dy < 13) shown[i] = !shown[i];
                else held = i;
                return true;
            }
            return false;
        }

        @Override
        public void removed() { save(); }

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
            if (t > 0) t = t * 10 / gameSeconds;
            // draw on a canvas with twice the resolution
            int width = this.width * 2, height = this.height * 2;
            g.pose().pushMatrix();
            g.pose().scale(0.5f, 0.5f);
            double x = Math.max(0, Math.min(10, t));
            int n = lanes.size();
            g.fill(0, 0, width, height, switch (type) {
                case RACE -> 0xFF2E7D32; case DUCK -> 0xFF1565C0; case ROCKET -> 0xFF0B0B2A;
                case LAVA -> 0xFF3B1F1F; case CHESTS -> 0xFF4E342E; default -> 0xFF87CEEB; });
            for (int i = 0; i < n; i++) {
                int rank = ranked.indexOf(lanes.get(i)), color = COLORS[i];
                String name = lanes.get(i);
                // enlarge each racer / player around its own spot
                double q0 = x / (10 + rank * 0.35);
                float ax = type == Game.RACE || type == Game.DUCK ? 10 + (int) (q0 * (width - 70)) : (i * 2 + 1) * width / (n * 2);
                float ay = type == Game.RACE || type == Game.DUCK ? 34 + i * (height - 68) / n
                        : type == Game.ROCKET ? height - 60 - (int) (q0 * (height - 110)) : height / 2;
                float k = type == Game.BALLOON ? 1 : type == Game.RACE || type == Game.DUCK ? 1.8f : 2;
                g.pose().pushMatrix();
                g.pose().translate(ax, ay);
                g.pose().scale(k, k);
                g.pose().translate(-ax, -ay);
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
                    int r = type == Game.BALLOON ? 16 + (int) (x * 2.4) : 13;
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
                    if (!gone && type != Game.BOMB && type != Game.CHESTS && type != Game.LAVA)
                        g.fill(cx - r / 2, cy - r / 2, cx - r / 4, cy - r / 4, 0x99FFFFFF);
                    g.centeredText(font, name, cx, height / 2 + 55 + (i % 2) * 11, gone ? 0xFF777777 : 0xFFFFFFFF);
                }
                g.pose().popMatrix();
            }
            if (type == Game.BOMB && t >= 0 && t < 10) {
                List<Integer> alive = new ArrayList<>();
                for (int i = 0; i < n; i++) {
                    int rank = ranked.indexOf(lanes.get(i));
                    if (rank == 0 || t < 10 - (rank - 1) * 8.0 / Math.max(1, n - 1)) alive.add(i);
                }
                int holder = alive.get((int) (t * 4) % alive.size());
                int bx = (holder * 2 + 1) * width / (n * 2);
                g.fill(bx - 14, height / 2 - 64, bx + 14, height / 2 - 36, 0xFF111111);
                g.fill(bx, height / 2 - 76, bx + 4, height / 2 - 64, 0xFFFF9800);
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
                reveal();
            }
            if (t >= 0 && t < 10) g.fill(20, height - 14, 20 + (int) ((width - 40) * (1 - t / 10)), height - 8, 0xFFFFC233);
            g.pose().popMatrix();
        }

        // closes by itself, the winner is in chat
        @Override
        public void tick() {
            if (System.currentTimeMillis() - began > (6 + gameSeconds) * 1000L) onClose();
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
