package dev.streamtools;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.client.renderer.PlayerSkinRenderCache;
import net.minecraft.client.renderer.RenderPipelines;
import org.joml.Matrix3x2f;
import com.mojang.authlib.GameProfile;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.entity.player.PlayerSkin;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.component.ResolvableProfile;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.file.*;
import java.time.LocalDate;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.concurrent.CompletionStage;
import java.util.regex.*;

/** Display only: never sends chat, commands or payments. */
public class Mod implements ClientModInitializer {
    enum Game { NONE, WHEEL, LAST, GUESS, MATH, AUCTION, BALLOON, HOLD, RACE, DUCK, ROCKET, LAVA, BOMB, CHESTS, PVP, SPRINT, HAZARD }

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
    static int theme = 0, opacity = 80, boxSize = 100, racers = 8;
    static boolean winSound = true, paySound = false, confetti = true, bars = true;
    static String menuName = "TurtleDrop's Giveaway Mod", winText = "{name} has won {prize}";
    static final int[] THEMES = {0xFFFFC233, 0xFF4DA3FF, 0xFF3DDC84, 0xFFFF5C8A, 0xFFB06CFF, 0xFFFF6B4A};
    static final String[] THEME_NAMES = {"Gold", "Ocean", "Emerald", "Pink", "Purple", "Sunset"};
    static int accent() { return 0xFF000000 | accentRgb; }

    // a bright colour with a soft glow around it
    static void neon(GuiGraphicsExtractor g, int x, int y, int w, int h, int color) {
        for (int k = 5; k > 0; k--) rounded(g, x - k, y - k, w + k * 2, h + k * 2, 0x16000000 | (color & 0x00FFFFFF));
        rounded(g, x, y, w, h, 0xFF000000 | color);
    }

    static void rounded(GuiGraphicsExtractor g, int x, int y, int w, int h, int color) {
        g.fill(x + 2, y, x + w - 2, y + h, color);
        g.fill(x + 1, y + 1, x + 2, y + h - 1, color);
        g.fill(x + w - 2, y + 1, x + w - 1, y + h - 1, color);
        g.fill(x, y + 2, x + 1, y + h - 2, color);
        g.fill(x + w - 1, y + 2, x + w, y + h - 2, color);
    }

    static ItemStack auctionItem = ItemStack.EMPTY;
    static String auctionName = "", lastWinner;
    static double startPrice = 1000;
    static ItemStack picked = ItemStack.EMPTY;
    static int pickedCount = 1;
    static String customName = "";
    static final Map<String, Double> bids = new LinkedHashMap<>();

    static int nameColor = 0, priceColor = 1;
    static boolean startSound = true, joinSound = true, bidSound = true, countSound = true, gameSounds = true,
            drumSound = false, bigSound = true;
    static String lastTitle = "";
    static final int[] CHAT_COLORS = {0x55FF55, 0xFF5555, 0xFFAA00, 0x55FFFF, 0xFF77CC, 0xAA66FF, 0x5599FF, 0xFFFF55, 0xFFFFFF};
    static final String[] COLOR_NAMES = {"Green", "Red", "Gold", "Aqua", "Pink", "Purple", "Blue", "Yellow", "White"};

    static Component tint(String text, int color) {
        return Component.literal(text).withStyle(st -> st.withColor(color));
    }

    static MutableComponent colored(String template, String name, String amount) {
        MutableComponent out = Component.literal("");
        for (String part : template.split("(?=\\{)|(?<=\\})")) {
            if (part.equals("{name}")) out.append(tint(name, nameRgb));
            else if (part.equals("{prize}")) out.append(tint(amount, priceRgb));
            else out.append(Component.literal(part));
        }
        return out;
    }

    static void sound(SoundEvent event, float pitch) {
        var p = Minecraft.getInstance().player;
        if (p != null) p.playSound(event, 1f, pitch);
    }

    static final float[] bs = {1, 1, 1, 1, 1, 1, 1, 1, 1};
    static final Map<java.lang.reflect.Field, Object> screenText = new HashMap<>();
    static String lastScreen = "";
    static long lastScreenAt;

    static long nextUnused, lastTickAt, sellUntil;
    static boolean frozen, twitchTried;
    static int scrollRow;

    // for a minute after /sell, everything the server shows is written to a file
    static void record(String where, String text) {
        if (System.currentTimeMillis() > sellUntil) return;
        try {
            Files.writeString(FILE.resolveSibling("streamersimple-sell.txt"), where + ": " + text + "\n",
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (Exception e) { System.err.println("streamersimple: " + e); }
    }

    static boolean timerFrozen;
    static long held, timerHeld;
    static int timerSeconds = 300, hideUnit = 0;
    static double hideNumber = 0;
    static final String[] UNITS = {"-", "K", "M", "B", "T"};

    // while paused the end moves with the clock, so the seconds stay still
    static void hold() {
        long now = System.currentTimeMillis();
        if (frozen) end = now + held;
        if (timerFrozen) timerEnd = now + timerHeld;
        if (auctionFrozen) auctionEnd = now + auctionHeld;
    }

    static void addTime(long ms, int which) {
        long now = System.currentTimeMillis();
        if (which == 1 && timerEnd > now) {
            timerHeld = Math.max(1000, timerHeld + ms);
            timerEnd = Math.max(now + 1000, timerEnd + ms);
            timerTotal = Math.max(1000, timerTotal + ms);
        } else if (which == 2 && auctionOn) {
            auctionHeld = Math.max(1000, auctionHeld + ms);
            auctionEnd = Math.max(now + 1000, auctionEnd + ms);
        } else if (which == 0 && game != Game.NONE) {
            if (ms > 0) closed = false;
            held = Math.max(1000, held + ms);
            end = Math.max(now + 1000, end + ms);
        }
    }

    static void pauseTime(int which) {
        long now = System.currentTimeMillis();
        if (which == 1 && timerEnd > now) {
            timerFrozen = !timerFrozen;
            timerHeld = timerEnd - now;
        } else if (which == 2 && auctionOn) {
            auctionFrozen = !auctionFrozen;
            auctionHeld = auctionEnd - now;
        } else if (which == 0 && game != Game.NONE) {
            frozen = !frozen;
            held = end - now;
        }
    }

    // 1500 -> 1.5k, but never round an amount that doesn't fit
    static String compact(double v) {
        String[] units = {"", "k", "m", "b", "t"};
        for (int i = 4; i >= 0; i--) {
            double unit = Math.pow(1000, i), q = Math.round(v / unit * 100) / 100.0;
            if (v >= unit && Math.abs(q * unit - v) < 0.001)
                return java.math.BigDecimal.valueOf(q).stripTrailingZeros().toPlainString() + units[i];
        }
        return java.math.BigDecimal.valueOf(v).stripTrailingZeros().toPlainString();
    }

    static void scan(Object target, int depth) {
        for (Class<?> c = target.getClass(); c != null && c != Object.class; c = c.getSuperclass())
            for (var f : c.getDeclaredFields()) {
                if (java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
                Class<?> type = f.getType();
                boolean text = Component.class.isAssignableFrom(type);
                boolean inner = depth < 1 && type.getName().startsWith("net.minecraft.client.gui")
                        && !Screen.class.isAssignableFrom(type) && !type.getSimpleName().contains("Chat");
                if (!text && !inner) continue;
                try {
                    f.setAccessible(true);
                    Object value = f.get(target);
                    if (value == null) continue;
                    if (inner) scan(value, depth + 1);
                    else if (screenText.put(f, value) != value) screenSale(((Component) value).getString());
                } catch (Exception e) { /* field not readable */ }
            }
    }

    static void screenSale(String raw) {
        String text = raw.replaceAll("§.", "").trim();
        record("screen", text);
        if (!text.contains("$") || balanceLine(text) || System.currentTimeMillis() < balanceUntil) return;
        boolean selling = fromSell(text);
        long now = System.currentTimeMillis();
        boolean repeat = text.equals(lastScreen) && now - lastScreenAt < 5000
                || raw.equals(lastRaw) && now - lastAt < 5000;
        lastScreen = text;
        lastScreenAt = now;
        if (repeat || GOT.matcher(text).find() || SENT.matcher(text).find()) return;
        seen.add(0, "[screen] " + text);
        if (seen.size() > 5) seen.remove(5);
        Matcher m = INCOME.matcher(text);
        if (selling || m.find()) sale(text);
    }

    static int variant;
    static final String[] SPRINTS = {"Pig Dash", "Turtle Race", "Car Race", "Boat Race", "Snail Race",
            "Frog Hop", "Bee Flight", "Fish Swim", "Minecart Rush", "Sheep Run"};
    static final String[] HAZARDS = {"Shark Attack", "Meteor Strike", "TNT Panic", "Thin Ice", "Anvil Rain",
            "Creeper Boom", "Trapdoors", "UFO Abduction", "Tornado", "Freeze Ray"};

    static double payNumber = 0;
    static int payUnit = 0;
    // menu categories (the Screen button is number 4 and stays at the bottom)
    static final int[] tabOrder = {0, 1, 3, 5, 6, 7, 12, 8, 9, 10, 11};
    static final int[] tabColor = {0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 3, 6};
    static final int[] CATEGORY_COLORS = {0xFF2E8B57, 0xFFB8860B, 0xFF2F6FB0, 0xFF3C8D40, 0xFFC0392B, 0xFF6A3FB5,
            0xFFC2477F, 0xFF12808A, 0xFFB35A1F, 0xFF55607A, 0xFF1F8A9A};
    static final String[] CATEGORY_COLOR_NAMES = {"Green", "Gold", "Blue", "Leaf", "Red", "Purple", "Pink", "Teal", "Orange", "Slate", "Cyan"};
    static int category;

    static String join(int[] values) {
        StringBuilder out = new StringBuilder();
        for (int v : values) out.append(v).append(',');
        return out.toString();
    }

    static void split(String text, int[] into) {
        if (text == null) return;
        String[] parts = text.split(",");
        if (parts.length != into.length) return;
        for (int i = 0; i < into.length; i++) into[i] = Integer.parseInt(parts[i]);
    }

    static boolean countSell = true, countAh = true, countBuy = true, countOrder = true, countIn = true, countOut = true;
    static final Pattern MONEY = Pattern.compile("\\$ ?([\\d.,]+[KMBTkmbt]?)");

    static boolean fromSell(String text) {
        if (System.currentTimeMillis() > sellUntil || text.contains("»")) return false;
        if (text.indexOf(':') >= 0 && !text.toLowerCase(Locale.ROOT).contains("sold")) return false;
        if (GOT.matcher(text).find() || SENT.matcher(text).find() || text.toLowerCase(Locale.ROOT).contains("bought")) return false;
        return MONEY.matcher(text).find();
    }

    static void sale(String text) {
        Matcher m = MONEY.matcher(text);
        double value = 0;
        while (m.find()) value = amount(m.group(1));
        String low = text.toLowerCase(Locale.ROOT);
        boolean counts = low.contains("bought your") ? countAh : low.contains("deliver") || low.contains("order") ? countOrder : countSell;
        if (counts && !paused) { earned += value; save(); }
    }

    // ---- menu animations
    static boolean animations = true, animOpen = true, animClose = true, animIntro = true, animWinner = true, animMoney = true, animPopup = true;
    static int animStyle, animSpeed = 1;
    static final String[] STYLES = {"Zoom", "Slide", "Drop"}, SPEEDS = {"Slow", "Normal", "Fast"};

    static long duration() { return 260; }

    static abstract class Animated extends Screen {
        private final long opened = System.currentTimeMillis();
        long closing;

        private final int kind;

        Animated(Component name, int kind) {
            super(name);
            this.kind = kind;
        }

        void begin(GuiGraphicsExtractor g) {
            float p = 1;
            if (closing != 0) p = 1 - Math.min(1f, (System.currentTimeMillis() - closing) / (float) duration());
            else if (animations && animOpen) p = Math.min(1f, (System.currentTimeMillis() - opened) / (float) duration());
            p = 1 - (1 - p) * (1 - p) * (1 - p);
            g.pose().pushMatrix();
            if (p >= 1) return;
            int style = menuStyle[kind];
            float small = Math.max(0.02f, p);
            if (style == 1) g.pose().translate((p - 1) * width, 0);
            else if (style == 2) g.pose().translate((1 - p) * width, 0);
            else if (style == 3) g.pose().translate(0, (p - 1) * height);
            else if (style == 4) g.pose().translate(0, (1 - p) * height);
            else if (style != 8) {
                if (style == 7) small += (float) Math.sin(p * Math.PI) * 0.18f;
                g.pose().translate(width / 2f, height / 2f);
                if (style == 5) g.pose().rotate((1 - p) * 3.14f);
                g.pose().scale(small, style == 6 ? 1 : small);
                g.pose().translate(-width / 2f, -height / 2f);
            }
        }

        void end(GuiGraphicsExtractor g) { g.pose().popMatrix(); }

        @Override
        public void onClose() {
            if (animations && animClose) {
                if (closing == 0) closing = System.currentTimeMillis();
            } else super.onClose();
        }

        @Override
        public void tick() {
            if (closing != 0 && System.currentTimeMillis() - closing >= duration()) super.onClose();
        }
    }

    static int accentRgb = 0x00E5FF, payRgb = 0xFF2BD6, nameRgb = 0x39FF14, priceRgb = 0xFF3131;
    static final int[] tabRgb = {0x39FF14, 0xFFB300, 0x2979FF, 0x00E676, 0xFF1744, 0xAA00FF, 0xFF4081, 0x00E5FF,
            0xFF6D00, 0x7C4DFF, 0x1DE9B6, 0xC6FF00, 0xF50057};
    static String joinCommand = "!join";
    // one entry per event: win, start, join, bid, countdown, out, drum, payment, big payment
    static final String[] EVENTS = {"Winning", "Starting", "Player joins", "Auction bid", "Countdown", "Players out",
            "Drum roll", "Payment", "Big payment"};
    static final int[] soundPick = {0, 6, 2, 3, 1, 7, 1, 0, 8};
    static final int[] soundPitch = {100, 100, 130, 160, 120, 100, 60, 160, 100};
    static final String[][] LIBRARY = {
            {"Level up", "entity.player.levelup"}, {"Orb", "entity.experience_orb.pickup"}, {"Chest open", "block.chest.open"},
            {"Anvil", "block.anvil.land"}, {"Big firework", "entity.firework_rocket.large_blast"},
            {"Twinkle", "entity.firework_rocket.twinkle"}, {"Rocket launch", "entity.firework_rocket.launch"},
            {"Firework", "entity.firework_rocket.blast"}, {"Thunder", "entity.lightning_bolt.thunder"},
            {"Lava pop", "block.lava.pop"}, {"Bell", "block.bell.use"}, {"Chime", "block.amethyst_block.chime"},
            {"Pling", "block.note_block.pling"}, {"Harp", "block.note_block.harp"}, {"Bass", "block.note_block.bass"},
            {"Xylophone", "block.note_block.xylophone"}, {"Guitar", "block.note_block.guitar"}, {"Flute", "block.note_block.flute"},
            {"Challenge done", "ui.toast.challenge_complete"}, {"Totem", "item.totem.use"}, {"Beacon on", "block.beacon.activate"},
            {"Beacon power", "block.beacon.power_select"}, {"Teleport", "entity.enderman.teleport"}, {"Portal", "block.portal.travel"},
            {"Dragon growl", "entity.ender_dragon.growl"}, {"Wither", "entity.wither.spawn"}, {"Villager yes", "entity.villager.yes"},
            {"Villager no", "entity.villager.no"}, {"Cat", "entity.cat.ambient"}, {"Pig", "entity.pig.ambient"},
            {"Item pickup", "entity.item.pickup"}, {"Glass break", "block.glass.break"}, {"Enchant", "block.enchantment_table.use"},
            {"Arrow hit", "entity.arrow.hit_player"}, {"Explosion", "entity.generic.explode"}, {"Blaze", "entity.blaze.shoot"}};

    static boolean soundOn(int slot) {
        boolean[] on = {winSound, startSound, joinSound, bidSound, countSound, gameSounds, drumSound, paySound, bigSound};
        return on[slot];
    }

    static void toggleSound(int slot) {
        if (slot == 0) winSound = !winSound;
        else if (slot == 1) startSound = !startSound;
        else if (slot == 2) joinSound = !joinSound;
        else if (slot == 3) bidSound = !bidSound;
        else if (slot == 4) countSound = !countSound;
        else if (slot == 5) gameSounds = !gameSounds;
        else if (slot == 6) drumSound = !drumSound;
        else if (slot == 7) paySound = !paySound;
        else bigSound = !bigSound;
    }

    static void preview(int slot) {
        String id = LIBRARY[Math.floorMod(soundPick[slot], LIBRARY.length)][1];
        sound(SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath("minecraft", id)), soundPitch[slot] / 100f);
    }

    static void play(int slot) {
        if (soundOn(slot)) preview(slot);
    }

    // menu styles, chosen separately for each menu
    static final String[] STYLE_NAMES = {"Zoom", "Slide left", "Slide right", "Drop", "Rise", "Spin", "Flip", "Bounce", "None"};
    static final String[] MENU_NAMES = {"Main menu", "Confirm menu", "Screen editor", "Item list", "Color wheel"};
    static final int[] menuStyle = {0, 7, 3, 4, 0};

    static boolean auctionOn, auctionFrozen, introAuction;
    static long auctionEnd, auctionHeld, balanceUntil;
    static int auctionSeconds = 120, dir = 1;
    static final Map<String, Double> paid = new LinkedHashMap<>();
    static final Set<String> joinedUsers = new HashSet<>();

    static int next(int value, int count) { return Math.floorMod(value + dir, count); }

    // "90", "90s", "10m" or "1h"
    static int parseTime(String text, int min, int fallback) {
        String t = text.trim().toLowerCase(Locale.ROOT);
        try {
            int unit = t.endsWith("h") ? 3600 : t.endsWith("m") ? 60 : 1;
            return Math.max(min, (int) (Double.parseDouble(t.replaceAll("[hms]$", "")) * unit));
        } catch (NumberFormatException e) { return fallback; }
    }

    static boolean balanceLine(String text) {
        String low = text.toLowerCase(Locale.ROOT);
        return low.contains("balance") || low.contains("you have $") || low.contains(" has $");
    }

    static void startAuction() {
        if (picked.isEmpty()) { say("§cChoose an item first"); return; }
        if (needValue && auctionValue <= 0) {
            wantPrice = true;
            String item = picked.getHoverName().getString();
            var p = Minecraft.getInstance().player;
            if (p != null) p.sendSystemMessage(Component.literal("§eSet a value first. Check the price of " + item + " ")
                    .append(link("§a[Open /ah]", new ClickEvent.SuggestCommand("/ah " + item.toLowerCase(Locale.ROOT)))));
            return;
        }
        if (auctionOn) refunds(null);
        removeStands();
        standsUntil = 0;
        auctionItem = picked.copy();
        auctionName = pickedCount + "x " + (customName.isEmpty() ? picked.getHoverName().getString() : customName);
        bids.clear();
        paid.clear();
        rejected.clear();
        wantPrice = false;
        lastBidders.clear();
        bid = 0;
        bidder = null;
        auctionOn = true;
        auctionFrozen = false;
        introAuction = true;
        startedAt = System.currentTimeMillis();
        auctionEnd = startedAt + auctionSeconds * 1000L;
        play(1);
        if (auctionValue > 0) say("§eAuction value " + fmt(auctionValue) + ": there are no overbids");
        if (auctionStack) say("§eBids stack: your payments add up");
        if (auctionValue > 0 && startPrice > auctionValue) say("§cThe start price is higher than the value, so no bid can count");
    }

    static void stopAuction() {
        if (!auctionOn) return;
        auctionOn = false;
        refunds(null);
    }

    static void finishAuction() {
        auctionOn = false;
        refunds(bidder);
        standsUntil = System.currentTimeMillis() + 10_000;
        if (bidder == null) { say("§6AUCTION: §fno bids"); return; }
        champion = bidder;
        championLine = "won " + auctionName + " for " + fmt(bid);
        championWaiting = true;
        var p = Minecraft.getInstance().player;
        if (p != null) p.sendSystemMessage(Component.literal("§6§lAUCTION: ")
                .append(colored("{name} won " + auctionName + " for {prize}", bidder, fmt(bid)))
                .append(link(" §b[Copy name]", new ClickEvent.CopyToClipboard(bidder))));
    }

    // everything a player paid goes back, except the winning bid itself
    static void refunds(String winner) {
        lastWinner = winner;
        paid.forEach((name, total) -> {
            var p = Minecraft.getInstance().player;
            double back = name.equals(winner) ? total - bids.getOrDefault(name, 0.0) : total;
            if (p == null || back <= 0) return;
            p.sendSystemMessage(Component.literal("§cRefund " + name + " " + fmt(back) + " ")
                    .append(link("§e[Refund]", new ClickEvent.SuggestCommand("/pay " + name + " " + compact(back)))));
        });
    }

    static void bidPaid(String name, double v) {
        paid.merge(name, v, Double::sum);
        double offer = auctionStack ? bids.getOrDefault(name, 0.0) + v : v;
        var p = Minecraft.getInstance().player;
        String problem = auctionFrozen ? " bid while paused " : auctionValue > 0 && offer > auctionValue ? " paid over the value (no overbids) "
                : !auctionStack && v < startPrice ? " is below the start price " : null;
        if (problem != null) {
            rejected.computeIfAbsent(name, k -> new ArrayList<>()).add(v);
            if (p != null) p.sendSystemMessage(Component.literal("§e" + name + problem + fmt(v) + " ")
                    .append(link("§c[Refund]", new ClickEvent.SuggestCommand("/pay " + name + " " + compact(v)))));
            return;
        }
        if (auctionStack) bids.put(name, offer);
        else bids.merge(name, v, Math::max);
        if (bids.get(name) < startPrice) return;
        lastBidders.remove(name);
        lastBidders.add(name);
        lastJoin = System.currentTimeMillis();
        if (bids.get(name) > bid) {
            bid = bids.get(name);
            bidder = name;
            play(3);
            auctionEnd = Math.max(auctionEnd, System.currentTimeMillis() + 10_000);
        }
    }

    static boolean autoStart, closed, startNow, claimOn = true, claimPending, bitsAlerts = true, subAlerts = true,
            raidAlerts = true, paymentFx = true, auctionStack, taxOnIn = true, taxOnOut = true;
    static int claimSeconds = 30, claimState;
    static String claimName = "", claimUser;
    static long claimEnd, claimAt;
    static double auctionValue;
    static final Map<String, String> userFor = new HashMap<>();

    static void startClosed() {
        if (game != Game.NONE && closed) startNow = true;
    }

    // ---- the winner has to speak up in Twitch chat
    static void claimTick() {
        long now = System.currentTimeMillis();
        if (claimPending && Minecraft.getInstance().gui.screen() == null) {
            claimPending = false;
            claimState = 1;
            claimEnd = now + claimSeconds * 1000L;
            say("§e" + claimName + " has " + claimSeconds + "s to type in Twitch chat");
        }
        if (claimState == 1 && now > claimEnd) {
            claimState = 3;
            claimAt = now;
            say("§c" + claimName + " did not claim the prize");
        }
    }

    static void claimChat(String user, String text) {
        if (claimState != 1) return;
        boolean theirs = claimUser != null ? user.equalsIgnoreCase(claimUser)
                : user.equalsIgnoreCase(claimName) || text.trim().equalsIgnoreCase("!claim " + claimName);
        if (!theirs) return;
        var me = Minecraft.getInstance().player;
        if (claimSay && me != null) me.connection.sendChat(claimName + " claimed");
        claimState = 2;
        claimAt = System.currentTimeMillis();
        say("§a" + claimName + " claimed the prize!");
        play(0);
    }

    static void claimBanner(GuiGraphicsExtractor g) {
        long now = System.currentTimeMillis();
        if (claimState == 0 || claimState > 1 && now - claimAt > 6000) return;
        var font = Minecraft.getInstance().font;
        String top = claimState == 1 ? claimName + ", type in Twitch chat to claim!  " + Math.max(0, (claimEnd - now + 999) / 1000) + "s"
                : claimState == 2 ? claimName + " CLAIMED THE PRIZE!" : claimName + " did not claim it";
        String bottom = claimState != 1 ? prize : claimUser != null ? "Twitch name: " + claimUser + " - type anything"
                : "(different Twitch name? type !claim " + claimName + ")";
        int w = Math.max(font.width(top), font.width(bottom)) + 24, x = g.guiWidth() / 2 - w / 2, y = 8;
        int color = claimState == 1 ? 0xFFD033 : claimState == 2 ? 0x39FF14 : 0xFF3131;
        neon(g, x, y, w, 30, color);
        rounded(g, x + 1, y + 1, w - 2, 28, 0xFF12121C);
        g.centeredText(font, top, g.guiWidth() / 2, y + 6, 0xFF000000 | color);
        g.centeredText(font, bottom, g.guiWidth() / 2, y + 18, 0xFFFFFFFF);
    }

    // sending a bidder money back takes it off their bid
    static void refundBid(String name, double v) {
        if (!auctionOn || !paid.containsKey(name)) return;
        double remaining = paid.get(name) - v;
        if (remaining > 0) paid.put(name, remaining);
        else paid.remove(name);
        if (bids.getOrDefault(name, 0.0) > remaining) bids.put(name, Math.max(0, remaining));
        if (bids.getOrDefault(name, 0.0) < startPrice) {
            bids.remove(name);
            lastBidders.remove(name);
        }
        bid = 0;
        bidder = null;
        for (String other : lastBidders)
            if (bids.getOrDefault(other, 0.0) > bid) {
                bid = bids.get(other);
                bidder = other;
            }
    }

    static Component taxLabel(double v) {
        return Component.literal(" (tax " + fmt(v * taxPercent / 100) + ")").withStyle(st -> st.withColor(0xFF4444));
    }

    record Bind(KeyMapping key, Runnable action) {}
    static final List<Bind> binds = new ArrayList<>();
    static boolean hudHidden, claimSay = true;
    static Game lastGame = Game.WHEEL;
    static int lastVariant;

    static void bind(String name, Runnable action) {
        binds.add(new Bind(key(name, InputConstants.UNKNOWN.getValue()), action));
    }

    static final Map<String, List<Double>> rejected = new HashMap<>();
    static boolean needValue = true, wantPrice, podium = true;

    // refunding a payment that never counted leaves the bid alone
    static boolean refundRejected(String name, double v) {
        List<Double> list = rejected.get(name);
        if (!auctionOn || list == null) return false;
        for (int i = 0; i < list.size(); i++)
            if (Math.abs(list.get(i) - v) <= v * 0.005) {
                list.remove(i);
                paid.merge(name, -v, Double::sum);
                return true;
            }
        return false;
    }

    // reads the cheapest price for the chosen item while /ah is open
    static void readPrice() {
        if (!wantPrice || picked.isEmpty() || !(Minecraft.getInstance().gui.screen() instanceof AbstractContainerScreen<?> open)) return;
        double best = 0;
        for (var slot : open.getMenu().slots) {
            ItemStack stack = slot.getItem();
            if (stack.isEmpty() || stack.getItem() != picked.getItem()) continue;
            var lore = stack.get(DataComponents.LORE);
            if (lore == null) continue;
            for (Component line : lore.lines()) {
                String text = line.getString();
                Matcher m = MONEY.matcher(text);
                if (!text.toLowerCase(Locale.ROOT).contains("price") || !m.find()) continue;
                double each = amount(m.group(1)) / Math.max(1, stack.getCount());
                if (each > 0 && (best == 0 || each < best)) best = each;
            }
        }
        if (best == 0) return;
        wantPrice = false;
        auctionValue = best * pickedCount;
        say("§aValue set from /ah: " + fmt(auctionValue) + ". Now start the auction.");
    }

    static boolean threeD = true;

    // ===== every game gets its own build and sky =====
    static final class Scenery {
        // floor, edge, under, ground, shape, decoration, sky top, sky bottom, far wall colours low / middle / high
        final String floor, edge, under, ground;
        final int shape, decor, skyTop, skyLow;
        final String[] walls;

        private Scenery(String row) {
            String[] p = row.split(" ");
            floor = p[0]; edge = p[1]; under = p[2]; ground = p[3];
            shape = Integer.parseInt(p[4]);
            decor = Integer.parseInt(p[5]);
            skyTop = 0xFF000000 | Integer.parseInt(p[6], 16);
            skyLow = 0xFF000000 | Integer.parseInt(p[7], 16);
            walls = new String[]{p[8] + "_concrete", p[9] + "_concrete", p[10] + "_concrete"};
        }

        private static final String[] HAZARD_ROWS = {
                "oak_planks spruce_planks spruce_log water 5 7 29B6F6 E1F5FE light_blue cyan blue",
                "blackstone netherrack basalt_side lava 7 8 1A0000 FF6F00 orange red black",
                "sandstone red_concrete sandstone sand 1 9 FF8A65 FFF3E0 yellow orange light_blue",
                "snow_block packed_ice blue_ice water 3 10 B3E5FC FFFFFF white light_blue blue",
                "cobblestone iron_block stone coarse_dirt 2 11 455A64 FFB74D orange brown gray",
                "moss_block mossy_cobblestone dirt grass_block 0 12 1B2A1B 7CB342 lime green black",
                "stone_bricks cracked_stone_bricks deepslate_tiles lava 5 13 311B92 B39DDB magenta purple black",
                "end_stone purpur_block obsidian moss_block 4 14 05051A 4A148C purple black black",
                "oak_planks hay_block dirt grass_block 1 15 546E7A CFD8DC light_gray gray gray",
                "blue_ice packed_ice snow_block snow_block 7 10 0D47A1 80DEEA cyan blue black"};
        private static final String[] SPRINT_ROWS = {
                "coarse_dirt oak_planks dirt grass_block 1 15 64B5F6 FFF9C4 yellow light_blue blue",
                "sand sandstone sandstone water 1 18 26C6DA FFE0B2 orange cyan light_blue",
                "gray_concrete white_concrete stone stone 1 5 1A237E FF8A65 orange purple blue",
                "sand oak_planks dirt water 1 18 0288D1 B3E5FC white light_blue blue",
                "mycelium_top mushroom_stem dirt moss_block 1 16 4A148C F48FB1 pink magenta purple",
                "mud moss_block dirt water 1 12 33691E C5E1A5 lime green cyan",
                "moss_block hay_block dirt grass_block 1 16 42A5F5 FFF59D yellow lime light_blue",
                "sand dark_prismarine dark_prismarine water 1 7 01579B 4DD0E1 cyan blue blue",
                "cobblestone oak_planks stone deepslate 1 4 12100E 5D4037 brown gray black",
                "moss_block oak_planks dirt grass_block 1 15 81D4FA F1F8E9 lime light_blue white"};

        static Scenery of(Game game, int style) {
            return new Scenery(switch (game) {
                case LAST -> "deepslate_tiles polished_deepslate deepslate water 3 2 0B0F1A 455A64 gray gray black";
                case BALLOON -> "white_wool light_blue_wool white_wool water 5 3 42A5F5 E3F2FD white light_blue blue";
                case HOLD -> "pink_wool white_wool pink_wool water 7 3 EC407A FFE0B2 orange pink purple";
                case LAVA -> "polished_blackstone_bricks nether_bricks blackstone lava 5 1 1A0505 E65100 red brown black";
                case BOMB -> "stone_bricks yellow_concrete stone stone 1 5 0D1B3E FF7043 orange purple blue";
                case CHESTS -> "cobblestone mossy_cobblestone stone deepslate 1 4 0A0806 3E2723 brown black black";
                case PVP -> "sand sandstone sandstone sand 4 6 FF7043 FFE0B2 yellow orange red";
                case WHEEL -> "quartz_block purple_concrete purpur_block water 0 0 1A0933 AB47BC magenta purple black";
                case HAZARD -> HAZARD_ROWS[style];
                case SPRINT -> SPRINT_ROWS[style];
                case RACE -> "dirt_path_top coarse_dirt dirt grass_block 1 17 42A5F5 FFE0B2 white light_blue blue";
                case DUCK -> "moss_block oak_planks dirt water 1 7 4FC3F7 DCEDC8 lime cyan light_blue";
                case ROCKET -> "gray_concrete iron_block stone stone 1 19 02020F 311B92 purple blue black";
                default -> "stone_bricks red_concrete dark_prismarine water 0 0 7B4FA0 FFC371 orange pink purple";
            });
        }

        // which cells make up the platform: disc, square, cross, diamond, ring, islands, strips, star
        boolean inside(int x, int z, double r) {
            double far = Math.sqrt(x * x + z * z);
            return switch (shape) {
                case 1 -> Math.abs(x) <= r * 0.85 && Math.abs(z) <= r * 0.85;
                case 2 -> Math.abs(x) <= r && Math.abs(z) <= r * 0.35 || Math.abs(z) <= r && Math.abs(x) <= r * 0.35;
                case 3 -> Math.abs(x) + Math.abs(z) <= r * 1.2;
                case 4 -> far <= r && far >= r * 0.4;
                case 5 -> far <= r && Math.floorMod(x, 4) < 3 && Math.floorMod(z, 4) < 3;
                case 6 -> Math.abs(x) <= r && Math.abs(z) <= r && Math.floorMod(z, 5) < 3;
                case 7 -> far <= r * (0.65 + 0.4 * Math.abs(Math.cos(Math.atan2(z, x) * 2.5)));
                default -> far <= r;
            };
        }

        // places players can stand, spread over whatever shape this is
        List<int[]> cells(double r) {
            List<int[]> out = new ArrayList<>();
            int reach = (int) Math.ceil(r) + 1;
            for (int x = -reach; x <= reach; x++)
                for (int z = -reach; z <= reach; z++)
                    if (inside(x, z, r - 1)) out.add(new int[]{x, z});
            if (out.isEmpty()) out.add(new int[]{0, 0});
            Collections.shuffle(out, new Random(shape * 31L + decor));
            return out;
        }

        private static void fill(Map<BlockPos, String> into, int x0, int y0, int z0, int x1, int y1, int z1, String block) {
            for (int x = x0; x <= x1; x++)
                for (int y = y0; y <= y1; y++)
                    for (int z = z0; z <= z1; z++) into.put(new BlockPos(x, y, z), block);
        }

        private static void cone(Map<BlockPos, String> into, int cx, int y0, int cz, int r, int high, String block, String tip) {
            for (int y = 0; y < high; y++) {
                int w = (int) Math.round(r * (1 - (double) y / high));
                for (int x = -w; x <= w; x++)
                    for (int z = -w; z <= w; z++)
                        if (x * x + z * z <= w * w + 1) into.put(new BlockPos(cx + x, y0 + y, cz + z), y >= high - 2 ? tip : block);
            }
        }

        private static void tree(Map<BlockPos, String> into, int x, int y, int z, String log, String leaves) {
            fill(into, x, y, z, x, y + 4, z, log);
            for (int a = -2; a <= 2; a++)
                for (int b = 0; b <= 2; b++)
                    for (int c = -2; c <= 2; c++)
                        if (Math.abs(a) + b + Math.abs(c) <= 3 && (a != 0 || c != 0 || b > 0)) into.put(new BlockPos(x + a, y + 4 + b, z + c), leaves);
        }

        private static void tower(Map<BlockPos, String> into, int x, int z, int w, int high, String block, String window, String top) {
            for (int y = -5; y < high; y++)
                fill(into, x, y, z, x + w, y, z + 1, y % 3 == 1 && y > 0 ? window : block);
            fill(into, x - 1, high, z, x + w + 1, high, z + 1, top);
        }

        // the scenery around the platform; "back" is how far behind the action it starts
        void decorate(Map<BlockPos, String> into, int back) {
            Random random = new Random(decor * 977L + 5);
            int y = -5;
            for (int side : new int[]{-1, 1}) {
                int x = side * 14, z = back;
                switch (decor) {
                    case 1 -> { cone(into, side * 17, y, z + 6, 9, 13, "blackstone", "magma_block"); fill(into, side * 17, 8, z + 6, side * 17, 9, z + 6, "shroomlight"); }
                    case 2 -> { for (int k = 0; k < 4; k++) cone(into, side * (9 + k * 4), y, z + k % 2 * 5, 2, 10 + random.nextInt(8), "deepslate", "iron_block"); }
                    case 3 -> { for (int k = 0; k < 5; k++) { int cx = side * (6 + k * 5), cy = 2 + random.nextInt(9), cz = z + random.nextInt(6);
                            fill(into, cx - 2, cy, cz, cx + 2, cy, cz + 1, "white_wool"); fill(into, cx - 1, cy + 1, cz, cx + 1, cy + 1, cz + 1, "white_wool"); } }
                    case 4 -> { for (int k = 0; k < 6; k++) { int cx = side * (9 + k * 3), cz = z - 4 + random.nextInt(10);
                            cone(into, cx, y, cz, 2, 6 + random.nextInt(8), "cobblestone", "stone"); into.put(new BlockPos(cx - side * 2, y + 3, cz), "glowstone"); } }
                    case 5 -> { for (int k = 0; k < 4; k++) tower(into, side * (7 + k * 6), z + k % 2 * 3, 3, 5 + random.nextInt(10), "gray_concrete", "glowstone", "light_gray_concrete"); }
                    case 6 -> { for (int k = -1; k < 5; k++) { int cx = side * (3 + k * 4); fill(into, cx, y, z + 3, cx + 1, 6, z + 4, "sandstone");
                            fill(into, cx - 1, 7, z + 3, cx + 2, 7, z + 4, "cut_sandstone"); into.put(new BlockPos(cx, 8, z + 3), "red_wool"); } }
                    case 7 -> { String[] coral = {"tube_coral_block", "brain_coral_block", "bubble_coral_block", "fire_coral_block", "horn_coral_block"};
                            for (int k = 0; k < 9; k++) cone(into, side * (10 + random.nextInt(14)), y, z - 6 + random.nextInt(14), 2, 3 + random.nextInt(6), coral[k % 5], coral[(k + 2) % 5]); }
                    case 8 -> { for (int k = 0; k < 6; k++) cone(into, side * (10 + random.nextInt(14)), y, z - 5 + random.nextInt(12), 3, 3 + random.nextInt(5), "blackstone", "magma_block"); }
                    case 9 -> { for (int k = 0; k < 5; k++) { int cx = side * (11 + random.nextInt(11)), cz = z - 6 + random.nextInt(12);
                            fill(into, cx, y, cz, cx + 1, y + 2 + k % 3, cz + 1, "tnt"); } cone(into, side * 19, y, z + 8, 8, 9, "sand", "sandstone"); }
                    case 10 -> { for (int k = 0; k < 8; k++) cone(into, side * (10 + random.nextInt(15)), y, z - 4 + random.nextInt(12), 2, 5 + random.nextInt(11), "packed_ice", "snow_block"); }
                    case 11 -> { fill(into, side * 13, y, z, side * 19, 1, z + 4, "bricks"); fill(into, side * 13, 2, z, side * 19, 2, z + 4, "dark_oak_planks");
                            fill(into, side * 17, 3, z + 2, side * 18, 9, z + 3, "cobblestone"); into.put(new BlockPos(side * 15, -1, z - 1), "shroomlight"); }
                    case 12 -> { for (int k = 0; k < 7; k++) tree(into, side * (9 + random.nextInt(15)), y + 1 + random.nextInt(3), z - 3 + random.nextInt(11), "dark_oak_log", "oak_leaves"); }
                    case 13 -> { tower(into, side * 14 - 2, z + 2, 4, 11, "stone_bricks", "black_concrete", "deepslate_tiles"); fill(into, side * 14, 12, z + 2, side * 14, 15, z + 2, "oak_log");
                            fill(into, side * 14 + 1, 14, z + 2, side * 14 + 3, 15, z + 2, "red_wool"); fill(into, -13, y, z + 4, 13, 2, z + 4, "stone_bricks"); }
                    case 14 -> { for (int k = 0; k < 4; k++) { int cx = side * (9 + k * 5), h = 4 + random.nextInt(9); fill(into, cx, y, z + k % 2 * 5, cx, h, z + k % 2 * 5, "purpur_pillar");
                            into.put(new BlockPos(cx, h + 1, z + k % 2 * 5), "shroomlight"); } }
                    case 15 -> { fill(into, side * 14 - 3, y, z + 3, side * 14 + 3, 2, z + 6, "red_concrete"); for (int k = 0; k < 4; k++) fill(into, side * 14 - 3 + k, 3 + k, z + 3, side * 14 + 3 - k, 3 + k, z + 6, "spruce_planks");
                            fill(into, side * 14 - 1, y, z + 3, side * 14 + 1, -1, z + 3, "white_concrete"); for (int k = 0; k < 4; k++) into.put(new BlockPos(side * (8 + k * 3), y + 1, z - 1), "hay_block");
                            tree(into, side * 22, y + 1, z + 2, "oak_log", "oak_leaves"); }
                    case 16 -> { for (int k = 0; k < 5; k++) { int cx = side * (10 + k * 4), cz = z - 2 + random.nextInt(9), h = 2 + random.nextInt(8);
                            fill(into, cx, y, cz, cx, h, cz, "mushroom_stem"); fill(into, cx - 2, h + 1, cz - 2, cx + 2, h + 1, cz + 2, k % 2 == 0 ? "red_mushroom_block" : "brown_mushroom_block"); } }
                    case 17 -> { for (int row = 0; row < 5; row++) { int sx = side < 0 ? -20 : 1; fill(into, sx, y, z + 2 + row * 2, sx + 19, -2 + row * 2, z + 3 + row * 2, "quartz_block");
                            for (int x2 = sx; x2 < sx + 20; x2 += 2) into.put(new BlockPos(x2, -1 + row * 2, z + 2 + row * 2), new String[]{"red_wool", "blue_wool", "yellow_wool", "lime_wool"}[random.nextInt(4)]); } }
                    case 18 -> { for (int k = 0; k < 3; k++) { int cx = side * (10 + k * 7), cz = z + k % 2 * 5; cone(into, cx, y, cz, 5, 4, "sand", "sand");
                            tree(into, cx, y + 3, cz, "jungle_log", "jungle_leaves"); } }
                    case 19 -> { for (int k = 0; k < 2; k++) { int cx = side * (13 + k * 8); fill(into, cx, y, z, cx, 12, z, "iron_block"); fill(into, cx + side, 2, z, cx + side, 2, z, "glowstone");
                            fill(into, cx - 2, 12, z, cx + 2, 12, z, "red_concrete"); fill(into, cx - 3, y, z - 3, cx + 3, y, z + 3, "light_gray_concrete"); } }
                    default -> { int gx = side * 9; fill(into, gx - 2, y, z, gx - 2, 5, z, "red_concrete"); fill(into, gx + 2, y, z, gx + 2, 5, z, "red_concrete");
                            fill(into, gx - 2, 4, z, gx + 2, 4, z, "red_concrete"); fill(into, gx - 3, 6, z, gx + 3, 6, z, "black_concrete");
                            into.put(new BlockPos(gx - 2, 7, z), "glowstone"); into.put(new BlockPos(gx + 2, 7, z), "glowstone"); }
                }
            }
        }

        // the platform players stand on, with its rim and what is underneath
        Map<BlockPos, String> platform(double r) {
            Map<BlockPos, String> into = new LinkedHashMap<>();
            int reach = (int) Math.ceil(r) + 1;
            for (int x = -reach; x <= reach; x++)
                for (int z = -reach; z <= reach; z++) {
                    if (!inside(x, z, r)) continue;
                    boolean rim = !inside(x + 1, z, r) || !inside(x - 1, z, r) || !inside(x, z + 1, r) || !inside(x, z - 1, r);
                    into.put(new BlockPos(x, -1, z), rim ? edge : floor);
                    into.put(new BlockPos(x, -2, z), under);
                    if (rim) into.put(new BlockPos(x, -3, z), under);
                }
            return into;
        }
    }

    // the key the player actually has set, for on-screen text
    static String keyName(String bindName) {
        for (Bind b : binds)
            if (b.key().getName().equals(bindName) && !b.key().isUnbound()) return b.key().getTranslatedKeyMessage().getString();
        return "the menu";
    }

    // ===== real builds: blocks and players that exist only on this computer =====
    static boolean realWorld = false;

    static final class Stage {
        static boolean running;
        private static final Map<BlockPos, BlockState> built = new LinkedHashMap<>();
        private static final List<RemotePlayer> actors = new ArrayList<>();
        private static List<String> ranked, lanes;
        private static ArmorStand camera;
        private static ClientLevel level;
        private static BlockPos origin;
        private static Game type;
        private static int style, ticks, outs;
        private static double radius;
        private static float health;

        private static BlockState state(String name) {
            return BuiltInRegistries.BLOCK.getValue(Identifier.fromNamespaceAndPath("minecraft", name)).defaultBlockState();
        }

        // only empty air is ever replaced, so nothing real gets covered up
        private static void put(int x, int y, int z, String block) {
            BlockPos pos = origin.offset(x, y, z);
            BlockState old = level.getBlockState(pos);
            if (!old.isAir()) return;
            built.put(pos, old);
            level.setBlock(pos, state(block), 18);
        }

        private static boolean race() {
            return type == Game.RACE || type == Game.DUCK || type == Game.ROCKET || type == Game.SPRINT;
        }

        private static int mode() {
            return switch (type) {
                case LAVA -> 1; case LAST -> 2; case CHESTS -> 3; case BOMB, BALLOON -> 4; case HOLD -> 6;
                case HAZARD -> new int[]{1, 3, 4, 1, 3, 4, 1, 5, 6, 7}[style];
                default -> 0;
            };
        }

        static boolean begin(Game game, List<String> order) {
            var mc = Minecraft.getInstance();
            if (mc.level == null || mc.player == null || running) return false;
            level = mc.level;
            type = game;
            style = variant;
            ranked = new ArrayList<>(order.subList(0, Math.min(30, order.size())));
            lanes = new ArrayList<>(ranked);
            Collections.shuffle(lanes);
            origin = mc.player.blockPosition().above(35);
            radius = Math.min(11, Math.max(6, Math.sqrt(lanes.size()) * 2.2));
            health = mc.player.getHealth();
            ticks = 0;
            outs = 0;
            build();
            for (int i = 0; i < lanes.size(); i++) actors.add(actor(lanes.get(i), -772000 - i));
            camera = new ArmorStand(level, origin.getX(), origin.getY() + 10, origin.getZ() - 20);
            camera.setId(-773000);
            camera.setNoGravity(true);
            camera.setInvisible(true);
            level.addEntity(camera);
            running = true;
            update();
            mc.setCameraEntity(camera);
            return true;
        }

        private static RemotePlayer actor(String name, int id) {
            GameProfile profile = new GameProfile(UUID.randomUUID(), name);
            RemotePlayer player = new RemotePlayer(level, profile) {
                @Override
                public PlayerSkin getSkin() {
                    skinOf(name);
                    return skinCache != null ? skinCache.getOrDefault(ResolvableProfile.createUnresolved(name)).playerSkin() : super.getSkin();
                }
            };
            player.setId(id);
            player.setNoGravity(true);
            level.addEntity(player);
            return player;
        }

        private static Scenery scenery;
        private static List<int[]> cells;

        private static void build() {
            scenery = Scenery.of(type, style);
            cells = scenery.cells(radius);
            String sea = scenery.ground;
            // the ground or sea below, with a rim that holds liquid in
            for (int x = -30; x <= 30; x++)
                for (int z = -18; z <= 28; z++) {
                    put(x, -7, z, "stone");
                    put(x, -6, z, Math.abs(x) == 30 || z == -18 || z == 28 ? "stone" : sea);
                }
            // tall colored walls far away make a different sky for every game
            for (int y = -5; y <= 30; y++) {
                String wall = scenery.walls[y < 4 ? 0 : y < 15 ? 1 : 2];
                for (int x = -31; x <= 31; x++) put(x, y, 29, wall);
                for (int z = -8; z <= 28; z++) {
                    put(-31, y, z, wall);
                    put(31, y, z, wall);
                }
            }
            for (int k = 0; k < 90; k++)
                put(RANDOM.nextInt(59) - 29, 10 + RANDOM.nextInt(20), 28, scenery.decor == 3 || scenery.decor == 17 ? "white_wool" : "glowstone");
            Map<BlockPos, String> blocks = new LinkedHashMap<>();
            if (race()) {
                boolean water = scenery.ground.equals("water");
                int half = lanes.size();
                for (int x = -20; x <= 20; x++) {
                    for (int z = -half; z < half; z++)
                        blocks.put(new BlockPos(x, -1, z), x == 16 ? (z & 1) == 0 ? "white_concrete" : "black_concrete"
                                : water ? "blue_stained_glass" : (z & 2) == 0 ? scenery.floor : scenery.edge);
                    blocks.put(new BlockPos(x, -1, -half - 1), "oak_planks");
                    blocks.put(new BlockPos(x, -1, half), "oak_planks");
                    blocks.put(new BlockPos(x, 0, half), "oak_fence");
                }
                for (int y = 0; y < 6; y++) {
                    blocks.put(new BlockPos(16, y, -half - 1), "red_concrete");
                    blocks.put(new BlockPos(16, y, half), "red_concrete");
                }
                for (int z = -half - 1; z <= half; z++) blocks.put(new BlockPos(16, 6, z), "gold_block");
                scenery.decorate(blocks, Math.min(16, half + 4));
            } else {
                blocks.putAll(scenery.platform(radius));
                scenery.decorate(blocks, (int) radius + 4);
            }
            blocks.forEach((pos, block) -> put(pos.getX(), pos.getY(), pos.getZ(), block.equals("mycelium_top") ? "mycelium"
                    : block.equals("basalt_side") ? "basalt" : block.equals("dirt_path_top") ? "dirt_path" : block));
        }

        private static double outTime(int rank) { return 10 - (rank - 1) * 8.0 / Math.max(1, lanes.size() - 1); }

        // -3..0 is the fly-in, 0..10 the game
        private static double time() {
            double t = ticks / 20.0 - 3;
            return t > 0 ? t * 10 / gameSeconds : t;
        }

        private static void particle(net.minecraft.core.particles.ParticleOptions kind, double x, double y, double z, int amount, double spread) {
            for (int i = 0; i < amount; i++)
                level.addParticle(kind, x + (RANDOM.nextDouble() - 0.5) * spread, y + RANDOM.nextDouble() * spread,
                        z + (RANDOM.nextDouble() - 0.5) * spread, 0, 0.05, 0);
        }

        private static void place(Entity entity, double x, double y, double z, float yaw) {
            entity.setPos(x, y, z);
            entity.setYRot(yaw);
            entity.setYHeadRot(yaw);
            entity.setYBodyRot(yaw);
        }

        static void update() {
            if (!running) return;
            var mc = Minecraft.getInstance();
            // get out at once if anything happens to the real player
            if (mc.level != level || mc.player == null || mc.player.hurtTime > 0 || mc.player.getHealth() < health - 0.5f
                    || mc.gui.screen() != null && ticks > 5) {
                stop(true);
                return;
            }
            ticks++;
            double t = time(), ox = origin.getX() + 0.5, oy = origin.getY(), oz = origin.getZ() + 0.5;
            int n = lanes.size(), mode = mode();
            double leader = -18;
            for (int i = 0; i < n; i++) {
                int rank = ranked.indexOf(lanes.get(i));
                RemotePlayer actor = actors.get(i);
                if (race()) {
                    double run = Math.max(0, Math.min(10, t)), q = run / (10 + rank * 0.35);
                    double x = -17 + 33 * (q + 0.035 * Math.sin(run * 3 + i * 2) * (1 - q));
                    leader = Math.max(leader, x);
                    double z = -n + i * 2 + 1;
                    place(actor, ox + x, oy + (t > 0 && t < 10 ? Math.abs(Math.sin(ticks * 0.6 + i)) * 0.25 : 0), oz + z - 0.5, -90);
                    if (t > 0 && t < 10 && ticks % 3 == 0) particle(ParticleTypes.CLOUD, ox + x - 1, oy + 0.2, oz + z, 1, 0.4);
                } else {
                    double live = Math.max(0, Math.min(t, rank == 0 ? 10 : outTime(rank)));
                    int[] home = cells.get(Math.floorMod(i * 97, cells.size()));
                    double x = home[0] + Math.sin(live * 2.1 + i) * 0.35, z = home[1] + Math.cos(live * 1.7 + i * 2) * 0.35;
                    double y = 0, gone = rank == 0 ? -1 : t - outTime(rank);
                    float yaw = (float) Math.toDegrees(Math.atan2(x, -z));
                    if (gone > 0) {
                        double away = Math.atan2(x, z);
                        if (mode == 0 || mode == 4) {
                            x += Math.sin(away) * gone * radius;
                            z += Math.cos(away) * gone * radius;
                            y = gone < 0.6 ? Math.sin(gone / 0.6 * Math.PI) * (mode == 4 ? 5 : 2) : -(gone - 0.6) * 9;
                        } else if (mode == 5) y = gone * 7;
                        else if (mode == 6) {
                            x += Math.sin(gone * 9) * gone * 2;
                            z += Math.cos(gone * 9) * gone * 2;
                            y = gone * 5;
                        } else if (mode == 1) y = -gone * gone * 7;
                        else if (mode == 2 || mode == 3) y = gone > 0.15 ? -60 : 0;
                        y = Math.max(y, mode == 5 || mode == 6 ? y : mode == 2 || mode == 3 ? -60 : -5.6);
                        if (mode == 5) particle(ParticleTypes.END_ROD, ox + x, oy + y - 0.5, oz + z, 2, 1);
                        if (y <= -5 && y > -6) particle(ParticleTypes.SPLASH, ox + x, oy - 4.8, oz + z, 20, 1.5);
                    }
                    place(actor, ox + x, oy + y, oz + z, yaw);
                    if (type == Game.PVP && gone <= 0 && t > 0 && (ticks + i * 3) % 7 == 0) {
                        particle(ParticleTypes.CRIT, ox + x, oy + 1, oz + z, 5, 1);
                    }
                }
                actor.calculateEntityAnimation(false);
            }
            // knock-out moment
            int gone = 0;
            for (int rank = 1; rank < n; rank++) if (t >= outTime(rank)) gone++;
            if (!race() && gone > outs) {
                outs = gone;
                int i = lanes.indexOf(ranked.get(n - gone));
                var who = actors.get(i);
                particle(mode == 4 || mode == 3 ? ParticleTypes.EXPLOSION : mode == 1 ? ParticleTypes.FLAME
                        : mode == 2 ? ParticleTypes.END_ROD : ParticleTypes.CLOUD, who.getX(), who.getY() + 0.5, who.getZ(), mode == 4 ? 3 : 40, 1.5);
                if (mode == 2) for (int k = 0; k < 40; k++) particle(ParticleTypes.END_ROD, who.getX(), who.getY() + k * 0.4, who.getZ(), 2, 0.4);
                play(5);
            }
            if (t >= 10 && ticks % 8 == 0)
                particle(ParticleTypes.FIREWORK, ox + (RANDOM.nextDouble() - 0.5) * 14, oy + 4, oz + (RANDOM.nextDouble() - 0.5) * 10, 30, 2);
            // camera: fly in, circle the arena, then go to the winner
            double cx, cy, cz, lx, ly, lz;
            if (race()) {
                double follow = Math.max(-14, Math.min(12, leader - 4));
                cx = ox + follow - 3;
                cy = oy + 6 + n * 0.35;
                cz = oz - n - 9;
                lx = ox + follow + 2;
                ly = oy;
                lz = oz;
            } else {
                double turn = t < 0 ? t * 0.7 : Math.sin(t * 0.35) * 0.7, far = radius + 7 + (t < 0 ? -t * 4 : 0);
                cx = ox + Math.sin(turn) * far;
                cz = oz - Math.cos(turn) * far;
                cy = oy + radius * 0.75 + 2 + (t < 0 ? -t * 2 : 0);
                lx = ox;
                ly = oy;
                lz = oz;
            }
            if (t >= 10) {
                var winner = actors.get(lanes.indexOf(ranked.get(0)));
                double swing = ticks * 0.03;
                lx = winner.getX();
                ly = winner.getY() + 1;
                lz = winner.getZ();
                cx = lx + Math.sin(swing) * 5;
                cz = lz - Math.cos(swing) * 5;
                cy = ly + 1.5;
            }
            double dx = lx - cx, dy = ly - cy, dz = lz - cz;
            float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
            place(camera, cx, cy - camera.getEyeHeight(), cz, yaw);
            camera.setXRot((float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz))));
            if (t >= 10 && ticks / 20.0 > 3 + gameSeconds + 5) stop(true);
        }

        static void stop(boolean announce) {
            if (!running) return;
            running = false;
            var mc = Minecraft.getInstance();
            if (mc.player != null) mc.setCameraEntity(mc.player);
            if (mc.level == level) {
                camera.discard();
                for (RemotePlayer actor : actors) actor.discard();
                built.forEach((pos, old) -> level.setBlock(pos, old, 18));
            }
            actors.clear();
            built.clear();
            if (announce) finish(ranked.get(0));
        }

        // title card and who just went out, drawn over the real view
        static void overlay(GuiGraphicsExtractor g) {
            if (!running) return;
            var font = Minecraft.getInstance().font;
            double t = time();
            int w = g.guiWidth(), h = g.guiHeight(), n = lanes.size();
            g.fill(0, 0, w, 14, 0xFF000000);
            g.fill(0, h - 14, w, h, 0xFF000000);
            if (t < 0.8) {
                String name = type == Game.SPRINT ? SPRINTS[style] : type == Game.HAZARD ? HAZARDS[style] : type == Game.PVP ? "Gladiators" : type.name();
                g.pose().pushMatrix();
                g.pose().translate(20, h * 0.66f);
                g.pose().scale(4, 4);
                g.text(font, name.toUpperCase(Locale.ROOT), 0, 0, 0xFFFFFFFF, true);
                g.pose().popMatrix();
                g.fill(20, (int) (h * 0.66f) + 40, 20 + font.width(name.toUpperCase(Locale.ROOT)) * 4, (int) (h * 0.66f) + 43, 0xFF40C4FF);
                g.text(font, n + " players  -  playing for " + prize, 20, (int) (h * 0.66f) + 48, 0xFFFFD54F, true);
            }
            if (!race() && outs > 0 && outs < n) g.text(font, ranked.get(n - outs) + " is out  (" + (n - outs) + " left)", w - 150, 20, 0xFFFF7777, true);
            if (t >= 10) {
                g.pose().pushMatrix();
                g.pose().translate(w / 2f, h - 60);
                g.pose().scale(3, 3);
                g.centeredText(font, ranked.get(0) + " WINS!", 0, 0, 0xFFFFD700);
                g.pose().popMatrix();
            }
            g.text(font, "Esc to end", w - 60, h - 11, 0xFFAAAAAA, false);
        }
    }

    // screen boxes: profit, taxes, minigame, timer, top payers (positions are fractions of the screen)
    static final String[] BOXES = {"Profit", "Taxes", "Giveaway", "Timer", "Top payers", "Popups", "Live order", "Auction", "Twitch chat"};
    static final float[] bx = {0.01f, 0.01f, 0.01f, 0.45f, 0.8f, 0.4f, 0.43f, 0.01f, 0.01f}, by = {0.3f, 0.45f, 0.6f, 0.03f, 0.3f, 0.12f, 0.48f, 0.25f, 0.68f};
    static final boolean[] shown = {true, true, true, true, false, true, true, true, true};
    static final int[] bw = new int[9], bh = new int[9];

    @Override
    public void onInitializeClient() {
        load();
        KeyMapping go = key("Start closed giveaway", InputConstants.KEY_G);
        KeyMapping menu = key("Streamer settings", InputConstants.KEY_O);
        KeyMapping reset = key("Reset profit/taxes (press twice)", InputConstants.KEY_V);
        KeyMapping pause = key("Pause profit/taxes", InputConstants.KEY_N);
        binds.add(new Bind(menu, null));
        binds.add(new Bind(go, null));
        binds.add(new Bind(reset, null));
        binds.add(new Bind(pause, null));
        bind("Start the last game again", () -> { variant = lastVariant; start(lastGame); });
        bind("Stop giveaway", () -> { game = Game.NONE; closed = false; });
        bind("Pause giveaway time", () -> pauseTime(0));
        bind("Add 30s to giveaway", () -> addTime(30_000, 0));
        bind("Start auction", Mod::startAuction);
        bind("Stop auction", Mod::stopAuction);
        bind("Start or stop timer", () -> {
            if (timerEnd > System.currentTimeMillis()) timerEnd = 0;
            else { timerTotal = timerSeconds * 1000L; timerEnd = System.currentTimeMillis() + timerTotal; }
            timerFrozen = false;
        });
        bind("Hide or show all boxes", () -> hudHidden = !hudHidden);
        bind("Twitch chat box on or off", () -> { shown[8] = !shown[8]; save(); });
        bind("Move screen boxes", () -> Minecraft.getInstance().gui.setScreen(new Editor()));
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            for (Bind b : binds)
                if (b.action() != null)
                    while (b.key().consumeClick()) b.action().run();
            while (go.consumeClick()) startClosed();
            while (menu.consumeClick()) mc.gui.setScreen(new Menu());
            while (pause.consumeClick()) togglePause();
            while (reset.consumeClick()) {
                if (System.currentTimeMillis() - resetAsked < 2000) { resetMoney(); resetAsked = 0; }
                else resetAsked = System.currentTimeMillis();
            }
            tick();
            updateStands();
            Stage.update();
            if (pendingPay != null && mc.gui.screen() == null) {
                mc.gui.setScreen(new Confirm(pendingPay));
                pendingPay = null;
            }
            scan(mc.gui, 0);
        });
        Identifier early = Identifier.fromNamespaceAndPath("streamersimple", "early");
        ClientReceiveMessageEvents.ALLOW_GAME.addPhaseOrdering(early, net.fabricmc.fabric.api.event.Event.DEFAULT_PHASE);
        ClientReceiveMessageEvents.ALLOW_GAME.register(early, (msg, overlay) -> {
            record(overlay ? "actionbar" : "chat", msg.getString());
            String raw = msg.getString();
            // the same text on chat and action bar at once is one payment
            boolean repeat = raw.equals(lastRaw) && overlay != lastOverlay && System.currentTimeMillis() - lastAt < 2000;
            lastRaw = raw; lastOverlay = overlay; lastAt = System.currentTimeMillis();
            if (!repeat) money(raw);
            Matcher m = GOT.matcher(raw.replaceAll("§.", "").trim());
            return !(m.find() && amount(m.group(2)) < hideUnder);
        });
        ClientSendMessageEvents.ALLOW_COMMAND.register(Mod::allowCommand);
        ClientSendMessageEvents.COMMAND.register(command -> {
            String first = command.trim().toLowerCase(Locale.ROOT).split(" ")[0];
            if (first.equals("sell")) sellUntil = System.currentTimeMillis() + 120_000;
            // checking balances must never count as money earned
            if (first.startsWith("bal") || first.equals("money") || first.equals("stats")) {
                sellUntil = 0;
                balanceUntil = System.currentTimeMillis() + 5_000;
            }
        });
        ClientReceiveMessageEvents.MODIFY_GAME.register((msg, overlay) -> {
            String clean = msg.getString().replaceAll("§.", "").trim();
            if (overlay) return msg;
            Matcher m = GOT.matcher(clean);
            if (m.find()) {
                MutableComponent in = colored("{name} paid you {prize}", m.group(1), "$" + m.group(2));
                return taxOnIn ? in.append(taxLabel(amount(m.group(2)))) : in;
            }
            Matcher out = PAID.matcher(clean);
            if (out.find()) {
                MutableComponent mine = colored("You paid {name} {prize}", out.group(1), "$" + out.group(2));
                return taxOnOut ? mine.append(taxLabel(amount(out.group(2)))) : mine;
            }
            return msg;
        });
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("streamersimple", "hud"), (g, delta) -> {
            if (hudHidden || Minecraft.getInstance().gui.screen() instanceof Editor) return;
            hold();
            for (int i = 0; i < BOXES.length; i++) if (shown[i]) box(g, i, false);
            hype(g);
            Stage.overlay(g);
            championOverlay(g);
            claimBanner(g);
            paymentEffect(g);
        });
    }

    static KeyMapping key(String name, int code) {
        return KeyMappingHelper.registerKeyMapping(new KeyMapping(name, code, KeyMapping.Category.MISC));
    }

    static long lastJoin;

    static final Map<String, ItemStack> heads = new HashMap<>();
    static String popName = "", popText = "";
    static long popAt, startedAt;
    static int lastTick;

    /** A player's skin head, drawn as a head item. */
    static ItemStack headStack(String name) {
        return heads.computeIfAbsent(name, n -> {
            ItemStack made = new ItemStack(Items.PLAYER_HEAD);
            made.set(DataComponents.PROFILE, ResolvableProfile.createUnresolved(n));
            return made;
        });
    }

    static void head(GuiGraphicsExtractor g, String name, int x, int y, int size) {
        ItemStack stack = headStack(name);
        g.pose().pushMatrix();
        g.pose().translate(x, y);
        g.pose().scale(size / 16f, size / 16f);
        g.item(stack, 0, 0);
        g.pose().popMatrix();
    }

    static void popup(String name, String text) {
        popName = name;
        popText = text;
        popAt = System.currentTimeMillis();
    }

    // start banner, join / bid pop-ups and the final countdown
    // a gift chest drops in with spinning light when something starts
    static void intro(GuiGraphicsExtractor g) {
        long age = System.currentTimeMillis() - startedAt;
        if (!animations || !animIntro || age > 2200) return;
        var font = Minecraft.getInstance().font;
        float out = age > 1800 ? (age - 1800) / 400f : 0, drop = Math.min(1f, age / 450f);
        int cx = g.guiWidth() / 2, cy = (int) (-60 + (g.guiHeight() / 2 + 40) * drop - out * g.guiHeight());
        g.pose().pushMatrix();
        g.pose().translate(cx, cy);
        for (int ray = 0; ray < 16; ray++) {
            g.pose().pushMatrix();
            g.pose().rotate(age / 700f + ray * 0.3927f);
            g.fill(24, -4, 100, 4, (THEMES[ray % THEMES.length] & 0x00FFFFFF) | 0x55000000);
            g.pose().popMatrix();
        }
        float bounce = 4 + (drop >= 1 ? (float) Math.abs(Math.sin(age / 130.0)) * 0.6f : 0);
        g.pose().scale(bounce, bounce);
        g.item(introAuction ? auctionItem : new ItemStack(Items.CHEST), -8, -8);
        g.pose().popMatrix();
        g.pose().pushMatrix();
        g.pose().translate(cx, cy + 48);
        g.pose().scale(3, 3);
        g.centeredText(font, introAuction ? "AUCTION" : "GIVEAWAY", 0, 0, THEMES[(int) (age / 120 % THEMES.length)]);
        g.pose().popMatrix();
        g.centeredText(font, introAuction ? auctionName : prize, cx, cy + 78, 0xFFFFFFFF);
    }

    static void hype(GuiGraphicsExtractor g) {
        intro(g);
        if (game == Game.NONE) return;
        var font = Minecraft.getInstance().font;
        long now = System.currentTimeMillis();
        int mid = g.guiWidth() / 2;
        long remaining = (end - now + 999) / 1000;
        if (remaining > 0 && remaining <= 5) {
            g.pose().pushMatrix();
            g.pose().translate(mid, g.guiHeight() / 2f - 60);
            float beat = 4 + ((end - now) % 1000) / 500f;
            g.pose().scale(beat, beat);
            g.centeredText(font, "" + remaining, 0, 0, remaining <= 2 ? 0xFFFF5555 : 0xFFFFD033);
            g.pose().popMatrix();
        }
    }

    // "starting" banner and who just joined, placed wherever the Popups box is
    static void popupBox(GuiGraphicsExtractor g, boolean editing) {
        var font = Minecraft.getInstance().font;
        long now = System.currentTimeMillis();
        boolean opening = now - startedAt < 2000, joined = animPopup && now - popAt < 1000;
        if (!editing && !opening && !joined) return;
        String top = joined ? popName : opening ? (introAuction ? "AUCTION!" : "GIVEAWAY!") : "PlayerName";
        String bottom = joined ? popText : opening ? (introAuction ? auctionName : prize) : "joined the giveaway!";
        int w = Math.max(150, Math.max(font.width(top), font.width(bottom)) + 48), h = 32;
        float size = boxSize / 100f * bs[5];
        bw[5] = (int) (w * size);
        bh[5] = (int) (h * size);
        g.pose().pushMatrix();
        g.pose().translate(Math.max(0, Math.min(g.guiWidth() - bw[5], (int) (bx[5] * g.guiWidth()))),
                Math.max(0, Math.min(g.guiHeight() - bh[5], (int) (by[5] * g.guiHeight()))));
        g.pose().scale(size, size);
        rounded(g, -1, -1, w + 2, h + 2, accent());
        rounded(g, 0, 0, w, h, 0xF0141420);
        if (joined && !popName.isEmpty()) head(g, popName, 5, 4, 24);
        else head(g, Minecraft.getInstance().getUser().getName(), 5, 4, 24);
        g.text(font, top, 36, 7, 0xFF000000 | nameRgb, true);
        g.text(font, bottom, 36, 19, 0xFFFFFFFF, true);
        g.pose().popMatrix();
    }

    static final List<String> lastBidders = new ArrayList<>();

    static void order(GuiGraphicsExtractor g, List<String> names) {
        var font = Minecraft.getInstance().font;
        rounded(g, 0, 0, 140, 56, 0xCC000000);
        g.centeredText(font, "LIVE ORDER", 70, 5, accent());
        for (int k = 0; k < Math.min(3, names.size()); k++)
            g.centeredText(font, (k + 1) + ". " + names.get(k), 70, 18 + k * 11, 0xFFFFFFFF);
    }

    // ---- floating auction display (only on this client)
    static int armor = 4;
    static final String[] ARMOR_NAMES = {"None", "Leather", "Chain", "Iron", "Gold", "Diamond", "Netherite"};
    static final Item[][] ARMOR = {null,
            {Items.LEATHER_CHESTPLATE, Items.LEATHER_LEGGINGS, Items.LEATHER_BOOTS},
            {Items.CHAINMAIL_CHESTPLATE, Items.CHAINMAIL_LEGGINGS, Items.CHAINMAIL_BOOTS},
            {Items.IRON_CHESTPLATE, Items.IRON_LEGGINGS, Items.IRON_BOOTS},
            {Items.GOLDEN_CHESTPLATE, Items.GOLDEN_LEGGINGS, Items.GOLDEN_BOOTS},
            {Items.DIAMOND_CHESTPLATE, Items.DIAMOND_LEGGINGS, Items.DIAMOND_BOOTS},
            {Items.NETHERITE_CHESTPLATE, Items.NETHERITE_LEGGINGS, Items.NETHERITE_BOOTS}};
    static ArmorStand bidderStand;
    static ItemEntity floating;
    static long standsUntil;
    static float spin;

    static ArmorStand stand(double x, double y, double z, float yaw, int id) {
        var level = Minecraft.getInstance().level;
        ArmorStand made = new ArmorStand(level, x, y, z);
        made.setId(id);
        made.setNoGravity(true);
        made.setInvisible(true);
        made.setCustomNameVisible(true);
        var scale = made.getAttribute(Attributes.SCALE);
        if (scale != null) scale.setBaseValue(0.65);
        turn(made, yaw);
        level.addEntity(made);
        return made;
    }

    static void turn(ArmorStand stand, float yaw) {
        stand.setYRot(yaw);
        stand.setYBodyRot(yaw);
        stand.setYHeadRot(yaw);
    }

    static void removeStands() {
        if (floating != null) floating.discard();
        if (bidderStand != null) bidderStand.discard();
        floating = null;
        bidderStand = null;
    }

    static void updateStands() {
        var mc = Minecraft.getInstance();
        boolean wanted = auctionOn || System.currentTimeMillis() < standsUntil;
        if (!wanted || mc.player == null || mc.level == null || bidderStand != null && bidderStand.level() != mc.level) {
            removeStands();
            return;
        }
        if (bidderStand == null) {
            float yaw = mc.player.getYRot();
            double rad = Math.toRadians(yaw);
            double x = mc.player.getX() - Math.sin(rad) * 3.5, y = mc.player.getY(), z = mc.player.getZ() + Math.cos(rad) * 3.5;
            bidderStand = stand(x, y, z, yaw + 180, -771002);
            // a dropped item spins and bobs on its own
            floating = new ItemEntity(mc.level, x, y + 1.85, z, auctionItem.copy(), 0, 0, 0);
            floating.setId(-771001);
            floating.setNoGravity(true);
            floating.setCustomNameVisible(true);
            mc.level.addEntity(floating);
        }
        if (auctionOn && floating != null)
            floating.setCustomName(Component.literal("§b" + auctionName + " §6" + left(auctionEnd)));
        String leader = auctionOn ? bidder : lastWinner;
        bidderStand.setCustomName(Component.literal(leader == null ? "§7No bids yet" : "§a" + leader + " §f- §e" + fmt(bid)));
        if (leader != null) {
            bidderStand.setItemSlot(EquipmentSlot.HEAD, headStack(leader));

        }
        EquipmentSlot[] slots = {EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
        for (int i = 0; i < 3; i++)
            bidderStand.setItemSlot(slots[i], ARMOR[armor] == null || leader == null ? ItemStack.EMPTY : new ItemStack(ARMOR[armor][i]));
    }

    // ---- winner animation
    static String champion = "", championLine = "";
    static long championAt;
    static boolean championWaiting;

    static void championOverlay(GuiGraphicsExtractor g) {
        if (!animations || !animWinner) { championWaiting = false; return; }
        if (championWaiting) {
            if (Minecraft.getInstance().gui.screen() != null) return;
            championWaiting = false;
            championAt = System.currentTimeMillis();
            play(0);
        }
        long age = System.currentTimeMillis() - championAt;
        if (champion.isEmpty() || age > 6000) return;
        var font = Minecraft.getInstance().font;
        int cx = g.guiWidth() / 2, cy = g.guiHeight() / 2 - 20;
        float grow = Math.min(1f, age / 500f);
        float pop = grow + (float) Math.sin(grow * Math.PI) * 0.25f;
        g.fill(0, cy - (int) (70 * grow), g.guiWidth(), cy + (int) (70 * grow), 0xB0000000);
        g.fill(0, cy - (int) (70 * grow), g.guiWidth(), cy - (int) (70 * grow) + 2, accent());
        g.fill(0, cy + (int) (70 * grow) - 2, g.guiWidth(), cy + (int) (70 * grow), accent());
        g.pose().pushMatrix();
        g.pose().translate(cx, cy - 12);
        for (int ray = 0; ray < 14; ray++) {
            g.pose().pushMatrix();
            g.pose().rotate(age / 900f + ray * 0.4488f);
            g.fill(26, -3, (int) (26 + 50 * pop), 3, (accent() & 0x00FFFFFF) | 0x66000000);
            g.pose().popMatrix();
        }
        g.pose().popMatrix();
        int size = (int) (48 * pop);
        rounded(g, cx - size / 2 - 3, cy - 12 - size / 2 - 3, size + 6, size + 6, accent());
        head(g, champion, cx - size / 2, cy - 12 - size / 2, size);
        g.pose().pushMatrix();
        g.pose().translate(cx, cy - 62);
        g.pose().scale(2 * pop, 2 * pop);
        g.centeredText(font, "WINNER!", 0, 0, THEMES[(int) (age / 120 % THEMES.length)]);
        g.pose().popMatrix();
        g.pose().pushMatrix();
        g.pose().translate(cx, cy + 26);
        g.pose().scale(2, 2);
        g.centeredText(font, champion, 0, 0, 0xFF000000 | nameRgb);
        g.pose().popMatrix();
        g.centeredText(font, championLine, cx, cy + 50, 0xFF000000 | priceRgb);
        for (int i = 0; confetti && i < 90; i++) {
            int x = (i * 97) % Math.max(1, g.guiWidth()), y = (int) ((age / (9 + i % 7) + i * 41) % Math.max(1, g.guiHeight()));
            g.fill(x, y, x + 3, y + 5, THEMES[i % THEMES.length]);
        }
    }

    static PlayerSkinRenderCache skinCache;
    static boolean skinSearched;

    // the game's own skin cache; found by type so its field name doesn't matter
    static PlayerSkinRenderCache findCache(Object target, int depth) {
        for (Class<?> c = target.getClass(); c != null && c != Object.class; c = c.getSuperclass())
            for (var f : c.getDeclaredFields()) {
                if (java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
                Class<?> type = f.getType();
                boolean match = type == PlayerSkinRenderCache.class;
                if (!match && (depth > 0 || !type.getName().startsWith("net.minecraft.client"))) continue;
                try {
                    f.setAccessible(true);
                    Object value = f.get(target);
                    if (match && value != null) return (PlayerSkinRenderCache) value;
                    if (value != null) {
                        var found = findCache(value, depth + 1);
                        if (found != null) return found;
                    }
                } catch (Exception e) { /* not readable */ }
            }
        return null;
    }

    static Identifier skinOf(String name) {
        if (!skinSearched) {
            skinSearched = true;
            skinCache = findCache(Minecraft.getInstance(), 0);
        }
        if (skinCache == null) return null;
        return skinCache.getOrDefault(ResolvableProfile.createUnresolved(name)).playerSkin().body().texturePath();
    }

    static void part(GuiGraphicsExtractor g, Identifier skin, int x, int y, int u, int v, int w, int h) {
        g.blit(RenderPipelines.GUI_TEXTURED, skin, x, y, u, v, w, h, w, h, 64, 64);
    }

    /** The player's whole skin, standing with its feet at (cx, feet). One skin pixel is "size" wide. */
    static void avatar(GuiGraphicsExtractor g, String name, int cx, int feet, float size, double swing) {
        if (!skinSearched) {
            skinSearched = true;
            skinCache = findCache(Minecraft.getInstance(), 0);
        }
        int step = (int) Math.round(Math.sin(swing) * 2);
        g.pose().pushMatrix();
        g.pose().translate(cx, feet);
        g.pose().scale(size, size);
        if (skinCache != null) {
            headStack(name);
            var skin = skinCache.getOrDefault(ResolvableProfile.createUnresolved(name)).playerSkin().body().texturePath();
            part(g, skin, -4 - step / 2, -12, 4, 20, 4, 12);
            part(g, skin, step / 2, -12, 20, 52, 4, 12);
            part(g, skin, -4, -24, 20, 20, 8, 12);
            part(g, skin, -8, -24 + step, 44, 20, 4, 12);
            part(g, skin, 4, -24 - step, 36, 52, 4, 12);
            part(g, skin, -4, -32, 8, 8, 8, 8);
            part(g, skin, -4, -32, 40, 8, 8, 8);
        } else {
            g.fill(-4, -24, 4, -12, 0xFF3F7FBF);
            g.fill(-4, -12, 4, 0, 0xFF283593);
            head(g, name, -8, -37, 16);
        }
        g.pose().popMatrix();
    }

    // ---- effects for big payments
    static double fxAmount;
    static long fxAt;
    static boolean fxIn;

    static double smallWin = 1e8, bigWin = 5e8, nukeWin = 1e9;
    static int fxLevel;
    static String fxText = "", fxLabel = "";
    static int fxColor = 0x55FF55;

    static int tier(double v) { return v >= nukeWin ? 3 : v >= bigWin ? 2 : v >= smallWin ? 1 : 0; }

    static void celebrate(int level, String text, String label, int color) {
        fxLevel = level;
        fxText = text;
        fxLabel = label;
        fxColor = color;
        fxAt = System.currentTimeMillis();
        if (!bigSound) return;
        preview(8);
        if (level > 1) sound(SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath("minecraft", "entity.firework_rocket.large_blast")), 1f);
        if (level > 2) {
            for (String id : new String[]{"entity.generic.explode", "entity.lightning_bolt.thunder", "entity.ender_dragon.growl"})
                sound(SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath("minecraft", id)), 0.8f);
        }
    }

    static void bigPayment(double v, boolean in) {
        if (paymentFx && tier(v) > 0) celebrate(tier(v), "+" + fmt(v), tier(v) == 3 ? "NUKE!" : tier(v) == 2 ? "HUGE PAYMENT!" : "BIG PAYMENT!", 0x55FF55);
    }

    static void blob(GuiGraphicsExtractor g, int cx, int cy, int r, int color) {
        for (int dy = -r; dy <= r; dy += 3) {
            int w = (int) Math.sqrt(r * r - dy * dy);
            g.fill(cx - w, cy + dy, cx + w, cy + dy + 3, color);
        }
    }

    static void paymentEffect(GuiGraphicsExtractor g) {
        if (!animations || !animMoney) return;
        int level = fxLevel;
        long age = System.currentTimeMillis() - fxAt, length = level >= 3 ? 6000 : 1200 + level * 1400L;
        if (level == 0 || age > length) return;
        var font = Minecraft.getInstance().font;
        int w = g.guiWidth(), h = g.guiHeight();
        float left = 1 - (float) age / length;
        g.pose().pushMatrix();
        if (level >= 3 && age < 2000) g.pose().translate((float) Math.sin(age / 20.0) * 7 * (1 - age / 2000f), (float) Math.cos(age / 17.0) * 5 * (1 - age / 2000f));
        if (level >= 3) {
            if (age < 500) g.fill(0, 0, w, h, (int) (255 * (1 - age / 500f)) << 24 | 0xFFFFFF);
            g.fill(0, 0, w, h, (int) (90 * left) << 24 | 0xFF5500);
            int rise = (int) Math.min(h / 3, age / 8), cx = w / 2, fade = (int) (220 * Math.min(1, left * 2));
            if (fade > 8) {
                // mushroom cloud
                for (int k = 0; k < 9; k++) blob(g, cx + (int) (Math.sin(k * 2 + age / 200.0) * 4), h - 20 - k * rise / 9, 16 - k / 2, fade << 24 | 0x8D6E63);
                for (int k = 0; k < 12; k++)
                    blob(g, cx + (int) (Math.cos(k * 0.52 + age / 600.0) * (20 + age / 60.0)), h - 30 - rise + (int) (Math.sin(k * 0.52) * 14), 22, fade << 24 | (k % 2 == 0 ? 0xFF7043 : 0xFFCA28));
                blob(g, cx, h - 34 - rise, 26, fade << 24 | 0xFFF59D);
            }
            for (int ring = 0; ring < 3; ring++) {
                double radius = (age - ring * 250) / 3.0;
                if (radius <= 0 || age > 2500) continue;
                for (int k = 0; k < 90; k++) {
                    int x = w / 2 + (int) (Math.cos(k * 0.0698) * radius), y = h - 30 + (int) (Math.sin(k * 0.0698) * radius * 0.6);
                    g.fill(x, y, x + 4, y + 4, 0xCCFFFFFF);
                }
            }
        }
        for (int i = 0; i < (level == 1 ? 40 : level == 2 ? 140 : 320); i++) {
            int x = (i * 97 + 13) % Math.max(1, w), y = (int) ((age / (4.0 + i % 4) + i * 53) % (h + 20)) - 10;
            g.fill(x, y, x + 2 + i % 3, y + 4, 0xFF000000 | THEMES[i % THEMES.length] & 0xFFFFFF);
        }
        for (int burst = 0; level >= 2 && burst < level * 3; burst++) {
            double phase = (age / 900.0 + burst * 0.29) % 1;
            int cx = 30 + (burst * 173) % Math.max(1, w - 60), cy = 30 + (burst * 97) % Math.max(1, h / 2);
            for (int k = 0; k < 24; k++) {
                int x = cx + (int) (Math.cos(k * 0.262) * phase * 50), y = cy + (int) (Math.sin(k * 0.262) * phase * 50);
                g.fill(x, y, x + 3, y + 3, 0xFF000000 | THEMES[(burst + k) % THEMES.length] & 0xFFFFFF);
            }
        }
        g.pose().translate(w / 2f, h / 4f);
        float scale = 1.3f + level * 0.8f + (age < 250 ? (250 - age) / 200f : 0);
        g.centeredText(font, fxLabel, 0, -22, THEMES[(int) (age / 100 % THEMES.length)]);
        g.pose().scale(scale, scale);
        g.centeredText(font, fxText, 0, 0, 0xFF000000 | fxColor);
        g.pose().popMatrix();
    }

    // ---- Twitch chat and alerts
    static final List<String> chatLines = new ArrayList<>();

    static void twitchLine(String line) {
        String tags = "";
        if (line.startsWith("@")) {
            int space = line.indexOf(' ');
            if (space < 0) return;
            tags = line.substring(1, space);
            line = line.substring(space + 1);
        }
        Map<String, String> tag = new HashMap<>();
        for (String part : tags.split(";")) {
            int eq = part.indexOf('=');
            if (eq > 0) tag.put(part.substring(0, eq), part.substring(eq + 1));
        }
        String who = tag.getOrDefault("display-name", "");
        if (line.contains(" USERNOTICE #")) {
            String kind = tag.getOrDefault("msg-id", "");
            if (kind.equals("raid")) { if (raidAlerts) celebrate(2, who + " RAID", tag.getOrDefault("msg-param-viewerCount", "?") + " viewers!", 0xFF5555); }
            else if (kind.contains("sub") && subAlerts) celebrate(2, who, kind.contains("gift") ? "GIFTED A SUB!" : "NEW SUB!", 0xAA66FF);
            return;
        }
        int bang = line.indexOf('!'), msg = line.indexOf(" PRIVMSG #");
        int colon = msg < 0 ? -1 : line.indexOf(" :", msg);
        if (bang < 2 || colon < 0) return;
        String user = line.substring(1, bang), text = line.substring(colon + 2);
        String shown = who.isEmpty() ? user : who;
        chatLines.add(shown + ": " + text);
        if (chatLines.size() > 8) chatLines.remove(0);
        if (bitsAlerts && tag.containsKey("bits")) {
            try { bits(shown, Integer.parseInt(tag.get("bits"))); } catch (NumberFormatException e) { /* ignore */ }
        }
        chat(user, text);
    }

    static void bits(String who, int count) {
        celebrate(count >= 1000 ? 3 : count >= 100 ? 2 : 1, count + " BITS", who + " cheered!", 0xAA66FF);
    }

    // ---- profit box with a graph
    static boolean profitFancy = true, profitGraph = true, profitInOut = true;
    static int profitFrame = 1;
    static String profitTitle = "PROFIT TODAY";
    static final String[] FRAMES = {"None", "Snow", "Glow"};
    static final List<Double> history = new ArrayList<>();

    // ---- confirm menu before /pay goes out
    static boolean payConfirm = true;
    static double payMin = 0;
    static int payColor = 6, paySize = 100;

    static String payColorName() {
        return Math.floorMod(payColor, THEMES.length + 1) == THEMES.length ? "Changing" : THEME_NAMES[Math.floorMod(payColor, THEMES.length + 1)];
    }

    // blends smoothly from one theme colour to the next
    static int shifting(long offset) {
        long now = System.currentTimeMillis() + offset;
        int from = THEMES[(int) (now / 900 % THEMES.length)], to = THEMES[(int) ((now / 900 + 1) % THEMES.length)];
        float mix = now % 900 / 900f;
        int out = 0xFF000000;
        for (int shift = 0; shift <= 16; shift += 8)
            out |= (int) (((from >> shift) & 255) * (1 - mix) + ((to >> shift) & 255) * mix) << shift;
        return out;
    }
    static String pendingPay, approvedPay;

    static boolean allowCommand(String command) {
        String[] p = command.trim().split("\\s+");
        if (!payConfirm || p.length != 3 || !p[0].equalsIgnoreCase("pay") || amount(p[2]) <= 0 || amount(p[2]) < payMin) return true;
        if (command.equals(approvedPay)) {
            approvedPay = null;
            return true;
        }
        pendingPay = command;
        return false;
    }

    static class Confirm extends Animated {
        private final String command, name;
        private final double value;

        Confirm(String command) {
            super(Component.literal("Confirm payment"), 1);
            this.command = command;
            String[] p = command.trim().split("\\s+");
            name = p[1];
            value = amount(p[2]);
        }

        @Override
        public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
            begin(g);
            int color = 0xFF000000 | payRgb;
            g.pose().pushMatrix();
            g.pose().translate(width / 2f, height / 2f);
            g.pose().scale(paySize / 100f, paySize / 100f);
            neon(g, -112, -72, 224, 144, payRgb);
            rounded(g, -110, -70, 220, 140, 0xFF10101C);
            g.centeredText(font, "CONFIRM PAYMENT", 0, -61, color);
            g.fill(-98, -48, 98, -47, color);
            rounded(g, -98, -40, 40, 40, color);
            head(g, name, -94, -36, 32);
            g.text(font, "You are paying", -50, -40, 0xFFAAAAAA, true);
            g.text(font, name, -50, -28, 0xFF000000 | nameRgb, true);
            g.pose().pushMatrix();
            g.pose().translate(-50, -15);
            g.pose().scale(2, 2);
            g.text(font, "$" + compact(value), 0, 0, 0xFF000000 | priceRgb, true);
            g.pose().popMatrix();
            double fee = value * taxPercent / 100;
            g.text(font, "+ " + fmt(fee) + " tax", -98, 10, 0xFFAAAAAA, true);
            String total = "Total: " + fmt(value + fee);
            g.text(font, total, 98 - font.width(total), 10, 0xFFFFFFFF, true);
            rounded(g, -98, 32, 94, 24, 0xFF8A2F3A);
            rounded(g, 4, 32, 94, 24, 0xFF1F7A4D);
            g.centeredText(font, "Cancel", -51, 40, 0xFFFFFFFF);
            g.centeredText(font, "Confirm", 51, 40, 0xFFFFFFFF);
            g.pose().popMatrix();
            end(g);
        }

        @Override
        public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
            double x = (event.x() - width / 2f) * 100 / paySize, y = (event.y() - height / 2f) * 100 / paySize;
            if (closing != 0 || y < 32 || y >= 56) return false;
            if (x >= -98 && x < -4) onClose();
            else if (x >= 4 && x < 98) {
                var player = Minecraft.getInstance().player;
                onClose();
                approvedPay = command;
                // the preview pays yourself, so it sends nothing
                if (player != null && !name.equalsIgnoreCase(Minecraft.getInstance().getUser().getName())) player.connection.sendCommand(command);
                approvedPay = null;
            }
            return true;
        }

        @Override
        public boolean isPauseScreen() { return false; }
    }

    static void giveawayCard(GuiGraphicsExtractor g, int slot) {
        var font = Minecraft.getInstance().font;
        long now = System.currentTimeMillis();
        boolean auction = slot == 7;
        boolean frozen = auction ? auctionFrozen : Mod.frozen;
        long end = auction ? auctionEnd : Mod.end;
        List<String> people = players;
        if (auction) {
            // highest bid ends up on top
            people = new ArrayList<>(lastBidders);
            people.sort(Comparator.comparingDouble(n -> bids.getOrDefault(n, 0.0)));
        }
        String head = (auction ? auctionName + " AUCTION" : prize + " GIVEAWAY").toUpperCase(Locale.ROOT);
        String how = "/pay " + Minecraft.getInstance().getUser().getName() + (auction ? " <bid>" : " 1");
        if (!auction && joinMode == 1) how = joinCommand + " <IGN>";
        if (!auction && joinMode == 2) how += "  or  " + joinCommand + " <IGN>";
        int rows = Math.min(3, people.size());
        int w = Math.max(160, Math.max(font.width(head), font.width(how)) + 24);
        String label = auctionValue > 0 ? "VALUE " + fmt(auctionValue) + " - NO OVERBIDS" : "AUCTIONING";
        if (auction) w = Math.max(w, 56 + Math.max(font.width(label), font.width(auctionName)));
        int extra = auction ? 38 : 0;
        int h = 66 + extra + rows * 19;
        float size = boxSize / 100f * bs[slot] * 0.7f;
        bw[slot] = (int) (w * size);
        bh[slot] = (int) (h * size);
        g.pose().pushMatrix();
        g.pose().translate(Math.max(0, Math.min(g.guiWidth() - bw[slot], (int) (bx[slot] * g.guiWidth()))),
                Math.max(0, Math.min(g.guiHeight() - bh[slot], (int) (by[slot] * g.guiHeight()))));
        g.pose().scale(size, size);
        // glow that breathes and lights that run round the card
        int glow = (int) (50 + 40 * Math.sin(now / 260.0)) << 24 | (accent() & 0x00FFFFFF);
        rounded(g, -3, -3, w + 6, 70, glow);
        rounded(g, 0, 0, w, 64, accent());
        for (int k = 0; k < 5; k++) {
            int at = (int) ((now / 8 + k * (w + 64) * 2L / 5) % ((w + 64) * 2));
            int lx = at < w ? at : at < w + 64 ? w - 2 : at < w * 2 + 64 ? w * 2 + 64 - at : 0;
            int ly = at < w ? 0 : at < w + 64 ? at - w : at < w * 2 + 64 ? 62 : (w + 64) * 2 - at;
            g.fill(lx, ly, lx + 3, ly + 3, 0xFFFFFFFF);
        }
        rounded(g, 1, 1, w - 2, 62, 0xF01C1230);
        g.centeredText(font, head, w / 2, 5, accent());
        boolean on = frozen || now / 500 % 2 == 0;
        if (on) g.fill(8, 19, 12, 23, frozen ? 0xFFFF5555 : 0xFF55FF88);
        g.text(font, frozen ? "PAUSED" : auction ? "BIDS OPEN" : closed ? "ENTRIES CLOSED" : "ENTRIES OPEN", 16, 17, 0xFFDDDDDD, true);
        String time = left(end);
        g.text(font, time, w - 8 - font.width(time), 17, end - now < 10_000 ? 0xFFFF5555 : 0xFFFFE566, true);
        float part = Math.max(0, Math.min(1, (end - now) / ((auction ? auctionSeconds : entrySeconds) * 1000f)));
        int filled = (int) ((w - 16) * part);
        rounded(g, 8, 28, w - 16, 7, 0xFF352850);
        g.fill(8, 29, 8 + filled, 34, 0xFFE5D84A);
        for (int stripe = (int) (now / 80 % 8); stripe < filled - 3; stripe += 8) g.fill(8 + stripe, 29, 11 + stripe, 34, 0x60FFFFFF);
        rounded(g, 8, 38, w - 16, 12, 0xFF120C22);
        g.centeredText(font, how, w / 2, 40, 0xFFB9FF9E);
        g.text(font, auction ? (bidder == null ? "Start " + fmt(startPrice) : "Top " + fmt(bid)) + (auctionStack ? "  BIDS STACK" : "") : "Surprise game", 8, 53, 0xFFBBBBBB, true);
        String count = auction ? lastBidders.size() + " bidding" : players.size() + (maxEntries > 0 ? "/" + maxEntries : "") + " joined";
        g.text(font, count, w - 8 - font.width(count), 53, 0xFF55FF88, true);
        if (auction) {
            rounded(g, 0, 66, w, 36, accent());
            rounded(g, 1, 67, w - 2, 34, 0xF01C1230);
            g.pose().pushMatrix();
            g.pose().translate(8, 68);
            g.pose().scale(2, 2);
            g.item(auctionItem, 0, 0);
            g.pose().popMatrix();
            g.text(font, label, 46, 73, 0xFF9A8FC0, true);
            g.text(font, font.plainSubstrByWidth(auctionName, w - 54), 46, 86, 0xFFFFFFFF, true);
        }
        for (int j = 0; j < rows; j++) {
            int number = people.size() - j, y = 66 + extra + j * 19;
            String name = people.get(number - 1);
            int slide = j == 0 && now - lastJoin < 250 ? (int) ((250 - (now - lastJoin)) / 3) : 0;
            rounded(g, slide, y, w, 17, 0xFF6A4BB0);
            rounded(g, slide + 1, y + 1, w - 2, 15, 0xF0241A3C);
            head(g, name, slide + 5, y + 2, 13);
            g.text(font, name, slide + 23, y + 5, 0xFF000000 | nameRgb, true);
            String tag = auction ? fmt(bids.getOrDefault(name, 0.0)) : "#" + number;
            g.text(font, tag, slide + w - 7 - font.width(tag), y + 5, 0xFF9A8FC0, true);
        }
        g.pose().popMatrix();
    }

    static void box(GuiGraphicsExtractor g, int i, boolean editing) {
        if (i == 5) { popupBox(g, editing); return; }
        if (i == 8) {
            if (chatLines.isEmpty() && !editing) return;
            var font = Minecraft.getInstance().font;
            List<String> lines = chatLines.isEmpty() ? List.of("viewer: hello!", "viewer2: " + joinCommand + " Steve") : chatLines;
            int w = 200, h = 17 + lines.size() * 11;
            float size = boxSize / 100f * bs[8];
            bw[8] = (int) (w * size);
            bh[8] = (int) (h * size);
            g.pose().pushMatrix();
            g.pose().translate(Math.max(0, Math.min(g.guiWidth() - bw[8], (int) (bx[8] * g.guiWidth()))),
                    Math.max(0, Math.min(g.guiHeight() - bh[8], (int) (by[8] * g.guiHeight()))));
            g.pose().scale(size, size);
            rounded(g, 0, 0, w, h, (opacity * 255 / 100) << 24 | 0x17121F);
            g.text(font, "TWITCH CHAT", 6, 4, 0xFFAA66FF, true);
            for (int k = 0; k < lines.size(); k++)
                g.text(font, font.plainSubstrByWidth(lines.get(k), w - 10), 6, 15 + k * 11, 0xFFFFFFFF, true);
            g.pose().popMatrix();
            return;
        }
        if (i == 6) {
            // only shown during a horse race; here it is just a sample to move around
            if (!editing) return;
            float size = bs[6];
            bw[6] = (int) (70 * size);
            bh[6] = (int) (28 * size);
            g.pose().pushMatrix();
            g.pose().translate(Math.max(0, Math.min(g.guiWidth() - bw[6], (int) (bx[6] * g.guiWidth()))),
                    Math.max(0, Math.min(g.guiHeight() - bh[6], (int) (by[6] * g.guiHeight()))));
            g.pose().scale(size * 0.5f, size * 0.5f);
            order(g, List.of("First", "Second", "Third"));
            g.pose().popMatrix();
            return;
        }
        boolean card = game != Game.NONE && game != Game.GUESS && game != Game.MATH;
        if (i == 7) {
            if (editing || auctionOn) giveawayCard(g, 7);
            return;
        }
        if (i == 2) {
            if (card || editing) { giveawayCard(g, 2); return; }
        }
        var font = Minecraft.getInstance().font;
        List<String> rows = new ArrayList<>();
        String title, value = null;
        int color;
        float progress = -1;
        double profit = earned - spent - tax;
        long now = System.currentTimeMillis();
        if (i == 0) {
            title = now - resetAsked < 2000 ? "PRESS AGAIN TO RESET" : paused ? "PROFIT (PAUSED)" : profitTitle;
            value = (profit >= 0 ? "+" : "") + fmt(profit);
            color = profit >= 0 ? 0xFF55FF55 : 0xFFFF5555;
        } else if (i == 1) {
            title = "TAXES LOST"; value = "-" + fmt(tax); color = 0xFFFF5555;
        } else if (i == 2) {
            rows.addAll(lines());
            if (rows.isEmpty() && !editing) return;
            title = "MINIGAME"; color = accent();
            if (game != Game.NONE) {
                value = left(end);
                progress = Math.max(0, Math.min(1, (end - now) / (entrySeconds * 1000f)));
            }
        } else if (i == 3) {
            if (timerEnd <= now && !editing) return;
            title = timerFrozen ? "TIMER (PAUSED)" : "TIMER"; value = left(timerEnd); color = 0xFF55CCFF;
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
        boolean icon = i == 2 && game == Game.AUCTION;
        if (icon) { h += 34; w = Math.max(w, 120); bw[i] = (int) (w * boxSize / 100f * bs[i]); }
        if (icon) bh[i] = (int) (h * boxSize / 100f * bs[i]);
        float size = boxSize / 100f * bs[i];
        bw[i] = (int) (w * size);
        bh[i] = (int) (h * size);
        int px = Math.max(0, Math.min(g.guiWidth() - bw[i], (int) (bx[i] * g.guiWidth())));
        int py = Math.max(0, Math.min(g.guiHeight() - bh[i], (int) (by[i] * g.guiHeight())));
        g.pose().pushMatrix();
        g.pose().translate(px, py);
        g.pose().scale(size, size);
        int x = 0, y = 0;
        int back = (opacity * 255 / 100) << 24 | 0x12121C;
        rounded(g, 2, 2, w, h, 0x50000000);
        rounded(g, x, y, w, h, back);
        g.fill(x + 3, y + 3, x + 5, y + h - 3, color);
        g.fill(x + 9, y + 13, x + w - 6, y + 14, 0x30FFFFFF);
        g.text(font, title, x + 9, y + 4, accent(), true);
        int ty = y + 15;
        if (value != null) {
            g.pose().pushMatrix();
            g.pose().translate(x + 9, ty);
            g.pose().scale(2, 2);
            g.text(font, value, 0, 0, color, true);
            g.pose().popMatrix();
            ty += 20;
        }
        if (icon) {
            g.pose().pushMatrix();
            g.pose().translate(x + 9, ty);
            g.pose().scale(2, 2);
            g.item(auctionItem, 0, 0);
            g.pose().popMatrix();
            if (bidder != null) head(g, bidder, x + w - 38, ty, 30);
            ty += 34;
        }
        for (String row : rows) { g.text(font, row, x + 9, ty, 0xFFFFFFFF, true); ty += 11; }
        if (progress >= 0) {
            g.fill(x + 9, ty, x + w - 9, ty + 2, 0x40FFFFFF);
            g.fill(x + 9, ty, x + 9 + (int) ((w - 18) * progress), ty + 2, color);
        }
        g.pose().popMatrix();
    }

    // [^:] stops players from faking a payment by typing it in chat.
    static final Pattern GOT = Pattern.compile("^[^:»]*?([.]?\\w{3,16}) paid you \\$ ?([\\d.,]+[KMBT]?)", Pattern.CASE_INSENSITIVE);
    static final Pattern SENT = Pattern.compile("^[^:»]*?You paid [.]?\\w{3,16} \\$ ?([\\d.,]+[KMBT]?)", Pattern.CASE_INSENSITIVE);

    static final Pattern PAID = Pattern.compile("^[^:»]*?You paid ([.]?\\w{3,16}) \\$ ?([\\d.,]+[KMBT]?)", Pattern.CASE_INSENSITIVE);
    static final String AMT = "\\$ ?([\\d.,]+[KMBT]?)";
    // income: /ah, /sell, /order and spawner sales (wording is a best guess)
    static final Pattern INCOME = pattern("^(?:\\+|[^:»]*?(?:bought your|you(?:'ve| have)? (?:sold|delivered|received|earned|got|made)|sold ))[^$:]*" + AMT);
    static final Pattern BOUGHT = pattern("^[^:»]*?You bought .+? for " + AMT);
    static Pattern pattern(String regex) { return Pattern.compile(regex, Pattern.CASE_INSENSITIVE); }

    static void money(String raw) {
        String s = raw.replaceAll("§.", "").trim();
        if (!s.contains("$") || balanceLine(s)) return;
        if (System.currentTimeMillis() < balanceUntil && !GOT.matcher(s).find() && !SENT.matcher(s).find()) return;
        seen.add(0, s);
        if (seen.size() > 5) seen.remove(5);
        Matcher got = GOT.matcher(s), sent = SENT.matcher(s), bought = BOUGHT.matcher(s);
        Matcher back = PAID.matcher(s);
        if (back.find() && !refundRejected(back.group(1), amount(back.group(2)))) refundBid(back.group(1), amount(back.group(2)));
        boolean selling = fromSell(s);
        if (got.find()) {
            String name = got.group(1);
            double v = amount(got.group(2));
            boolean entry = Math.abs(v - price) < 0.001 && joinMode != 1 && game != Game.NONE && game != Game.GUESS && game != Game.MATH;
            payers.merge(name, v, Double::sum);
            bigPayment(v, true);
            if (entry && (frozen || closed)) {
                var p = Minecraft.getInstance().player;
                if (p != null) p.sendSystemMessage(Component.literal("§e" + name + " paid while entries are closed ")
                        .append(link("§c[Refund]", new ClickEvent.SuggestCommand("/pay " + name + " " + compact(v)))));
            } else if (entry && collecting()) join(name);
            else if (auctionOn) bidPaid(name, v);
            play(7);
            if (!paused && countIn) earned += v;
        } else if (paused) return;
        else if (selling) sale(s);
        else if (sent.find()) {
            if (!countOut) return;
            double v = amount(sent.group(1));
            spent += v;
            tax += v * taxPercent / 100;
        } else if (bought.find()) { if (countBuy) spent += amount(bought.group(1)); }
        else {
            Matcher m = INCOME.matcher(s);
            if (m.find()) sale(s);
        }
        save();
    }

    static void togglePause() {
        paused = !paused;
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
        return !frozen && !closed && (game == Game.WHEEL || game == Game.LAST || game.ordinal() >= Game.BALLOON.ordinal()) && nextStep == 0;
    }

    static void join(String name) {
        if (players.contains(name) || maxEntries > 0 && players.size() >= maxEntries) return;
        players.add(name);
        lastJoin = System.currentTimeMillis();
        play(2);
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
        closed = false;
        startNow = false;
        claimState = 0;
        claimPending = false;
        userFor.clear();
        startedAt = System.currentTimeMillis();
        introAuction = false;
        champion = "";
        championWaiting = false;
        frozen = false;
        popAt = 0;
        lastTick = 0;
        play(1);
        game = g;
        lastGame = g;
        lastVariant = variant;
        players.clear();
        joinedUsers.clear();
        status = "";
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
        claimChat(user, text);
        String[] w = text.trim().split("\\s+");
        if (joinMode != 0 && collecting() && w.length == 2 && w[0].equalsIgnoreCase(joinCommand)
                && !joinedUsers.contains(user) && !players.contains(w[1])) {
            join(w[1]);
            joinedUsers.add(user);
            userFor.put(w[1], user);
        }
        if ((game == Game.GUESS || game == Game.MATH) && text.trim().equals(String.valueOf(answer))) finish(user);
    }

    static void finish(String winner) {
        game = Game.NONE;
        status = "";
        var p = Minecraft.getInstance().player;
        if (winner == null) { say("§6GIVEAWAY: §fno winner"); return; }
        champion = winner;
        championLine = "won " + prize;
        championWaiting = true;
        if (claimOn) {
            claimName = winner;
            claimUser = userFor.get(winner);
            claimPending = true;
        }
        if (p != null) p.sendSystemMessage(Component.literal("§6§lGIVEAWAY: ").append(colored(winText, winner, prize))
                .append(link(" §b[Copy name]", new ClickEvent.CopyToClipboard(winner))));
    }

    static Component link(String label, ClickEvent click) {
        return Component.literal(label).withStyle(st -> st.withClickEvent(click)
                .withHoverEvent(new HoverEvent.ShowText(Component.literal("Click"))));
    }

    static void tick() {
        String today = LocalDate.now().toString();
        if (!today.equals(day)) { day = today; earned = spent = tax = 0; save(); }
        long now = System.currentTimeMillis();
        if (!twitchTried && Minecraft.getInstance().player != null) {
            twitchTried = true;
            if (channel.isEmpty()) channel = "turtledropz";
            connect();
        }
        var open = Minecraft.getInstance().gui.screen();
        if (open != null && System.currentTimeMillis() < sellUntil && !open.getTitle().getString().equals(lastTitle)) {
            lastTitle = open.getTitle().getString();
            record("window", lastTitle);
        }
        hold();
        lastTickAt = now;
        readPrice();
        claimTick();
        if (auctionOn && now >= auctionEnd) finishAuction();
        int remaining = (int) ((end - now + 999) / 1000);
        if (game != Game.NONE && remaining > 0 && remaining <= 5 && remaining != lastTick) {
            lastTick = remaining;
            play(4);
        }
        if (game == Game.NONE || now < end && !startNow) return;
        if (!autoStart && !startNow && game != Game.GUESS && game != Game.MATH) {
            if (!closed) {
                closed = true;
                say("§eEntries closed. Start the game with " + keyName("Start closed giveaway") + (keyName("Start closed giveaway").equals("the menu") ? "." : " or from the menu."));
            }
            return;
        }
        closed = false;
        startNow = false;
        switch (game) {
            case GUESS, MATH -> { say("§7The answer was " + answer); finish(null); }
            case WHEEL, LAST, BALLOON, HOLD, RACE, DUCK, ROCKET, LAVA, BOMB, CHESTS, PVP, SPRINT, HAZARD -> {
                if (players.isEmpty()) { finish(null); return; }
                // shuffle first, so the winner (index 0) is a fair pick from everyone who joined
                List<String> order = new ArrayList<>(players);
                Collections.shuffle(order);
                if (!realWorld || !Stage.begin(game, order)) Minecraft.getInstance().gui.setScreen(new Show(game, order));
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
                if (joinMode == 1) how = joinCommand + " YourName in Twitch chat";
                if (joinMode == 2) how += " or " + joinCommand + " YourName";
                out.add("§eEnter: " + how);
                out.add("§e" + players.size() + (maxEntries > 0 ? "/" + maxEntries : "") + " joined");
                if (game == Game.WHEEL && nextStep != 0 && !players.isEmpty())
                    out.add("§6§lSPINNING: " + players.get((int) (System.currentTimeMillis() / 120 % players.size())));
            }
            case GUESS, MATH -> out.add("§e" + question);
            case AUCTION -> {
                out.add("§b" + auctionName);
                out.add("§eBid: /pay " + Minecraft.getInstance().getUser().getName() + " <amount>");
                out.add("§f" + (bidder == null ? "Starting at " + fmt(startPrice) : "Top: " + bidder + " " + fmt(bid)));
            }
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
                        else Minecraft.getInstance().execute(() -> twitchLine(line));
                    }
                    buffer.setLength(0);
                }
                ws.request(1);
                return null;
            }
        }).thenAccept(ws -> {
            twitch = ws;
            ws.sendText("CAP REQ :twitch.tv/tags twitch.tv/commands", true)
              .thenCompose(w -> w.sendText("NICK justinfan" + (10000 + RANDOM.nextInt(80000)), true))
              .thenCompose(w -> w.sendText("JOIN #" + channel.toLowerCase(Locale.ROOT), true));
            Minecraft.getInstance().execute(() -> say("§aTwitch connected: " + channel));
        }).exceptionally(e -> { Minecraft.getInstance().execute(() -> say("§cTwitch failed")); return null; });
    }

    static void save() {
        Properties p = new Properties();
        String[][] values = {{"channel", channel}, {"prize", prize}, {"day", day}, {"earned", "" + earned},
                {"spent", "" + spent}, {"tax", "" + tax}, {"payConfirm", "" + payConfirm}, {"payMin", "" + payMin}, {"payStyle", "" + payColor}, {"paySize", "" + paySize}, {"armor", "" + armor}, {"hideUnit", "" + hideUnit}, {"hideNumber", "" + hideNumber}, {"timerSeconds", "" + timerSeconds}, {"nameColor", "" + nameColor}, {"priceColor", "" + priceColor}, {"gameSounds", "" + gameSounds}, {"startSound", "" + startSound}, {"joinSound", "" + joinSound}, {"bidSound", "" + bidSound}, {"countSound", "" + countSound}, {"drumSound", "" + drumSound}, {"bigSound", "" + bigSound}, {"payNumber", "" + payNumber}, {"payUnit", "" + payUnit}, {"countSell", "" + countSell}, {"countAh", "" + countAh}, {"countBuy", "" + countBuy}, {"countOrder", "" + countOrder}, {"countIn", "" + countIn}, {"countOut", "" + countOut}, {"animations", "" + animations}, {"animOpen", "" + animOpen}, {"animClose", "" + animClose}, {"animIntro", "" + animIntro}, {"animWinner", "" + animWinner}, {"animMoney", "" + animMoney}, {"animPopup", "" + animPopup}, {"animStyle", "" + animStyle}, {"animSpeed", "" + animSpeed}, {"autoStart", "" + autoStart}, {"claimOn", "" + claimOn}, {"bitsAlerts", "" + bitsAlerts}, {"subAlerts", "" + subAlerts}, {"raidAlerts", "" + raidAlerts}, {"paymentFx", "" + paymentFx}, {"auctionStack", "" + auctionStack}, {"taxOnIn", "" + taxOnIn}, {"taxOnOut", "" + taxOnOut}, {"claimSeconds", "" + claimSeconds}, {"claimSay", "" + claimSay}, {"needValue", "" + needValue}, {"podium", "" + podium}, {"threeD", "" + threeD}, {"realWorld", "" + realWorld}, {"tabOrder", join(tabOrder)}, {"auctionSeconds", "" + auctionSeconds}, {"smallWin", "" + smallWin}, {"bigWin", "" + bigWin}, {"nukeWin", "" + nukeWin}, {"profitFancy", "" + profitFancy}, {"profitGraph", "" + profitGraph}, {"profitInOut", "" + profitInOut}, {"profitFrame", "" + profitFrame}, {"profitTitle", profitTitle}, {"accentRgb", "" + accentRgb}, {"payRgb", "" + payRgb}, {"nameRgb", "" + nameRgb}, {"priceRgb", "" + priceRgb}, {"tabRgb", join(tabRgb)}, {"soundPick", join(soundPick)}, {"soundPitch", join(soundPitch)}, {"menuStyle", join(menuStyle)}, {"joinCommand", joinCommand}, {"paySound", "" + paySound}, {"winSound", "" + winSound}, {"tabColor", join(tabColor)}, {"taxPercent", "" + taxPercent},
                {"hideUnder", "" + hideUnder}, {"entry", "" + entrySeconds}, {"game", "" + gameSeconds},
                {"max", "" + maxEntries}, {"mode", "" + joinMode}, {"theme", "" + theme}, {"opacity", "" + opacity},
                {"size", "" + boxSize}, {"racers", "" + racers}, {"winSound", "" + winSound}, {"paySound", "" + paySound},
                {"confetti", "" + confetti}, {"bars", "" + bars}, {"menuName", menuName}, {"winText", winText}};
        for (String[] v : values) p.setProperty(v[0], v[1]);
        for (int i = 0; i < BOXES.length; i++) p.setProperty("box" + i, bx[i] + "," + by[i] + "," + shown[i] + "," + bs[i]);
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
            payConfirm = Boolean.parseBoolean(p.getProperty("payConfirm", "true"));
            payMin = 0;
            payColor = (int) num(p, "payStyle", 6);
            paySize = (int) num(p, "paySize", 100);
            armor = Math.floorMod((int) num(p, "armor", 4), ARMOR_NAMES.length);
            nameColor = (int) num(p, "nameColor", 0);
            priceColor = (int) num(p, "priceColor", 1);
            gameSounds = Boolean.parseBoolean(p.getProperty("gameSounds", "true"));
            startSound = Boolean.parseBoolean(p.getProperty("startSound", "true"));
            joinSound = Boolean.parseBoolean(p.getProperty("joinSound", "true"));
            bidSound = Boolean.parseBoolean(p.getProperty("bidSound", "true"));
            countSound = Boolean.parseBoolean(p.getProperty("countSound", "true"));
            drumSound = Boolean.parseBoolean(p.getProperty("drumSound", "false"));
            bigSound = Boolean.parseBoolean(p.getProperty("bigSound", "true"));
            payNumber = num(p, "payNumber", 0);
            payUnit = (int) num(p, "payUnit", 0);
            countSell = Boolean.parseBoolean(p.getProperty("countSell", "true"));
            countAh = Boolean.parseBoolean(p.getProperty("countAh", "true"));
            countBuy = Boolean.parseBoolean(p.getProperty("countBuy", "true"));
            countOrder = Boolean.parseBoolean(p.getProperty("countOrder", "true"));
            countIn = Boolean.parseBoolean(p.getProperty("countIn", "true"));
            countOut = Boolean.parseBoolean(p.getProperty("countOut", "true"));
            animations = Boolean.parseBoolean(p.getProperty("animations", "true"));
            animOpen = Boolean.parseBoolean(p.getProperty("animOpen", "true"));
            animClose = Boolean.parseBoolean(p.getProperty("animClose", "true"));
            animIntro = Boolean.parseBoolean(p.getProperty("animIntro", "true"));
            animWinner = Boolean.parseBoolean(p.getProperty("animWinner", "true"));
            animMoney = Boolean.parseBoolean(p.getProperty("animMoney", "true"));
            animPopup = Boolean.parseBoolean(p.getProperty("animPopup", "true"));
            animStyle = Math.floorMod((int) num(p, "animStyle", 0), 3);
            animSpeed = Math.floorMod((int) num(p, "animSpeed", 1), 3);
            autoStart = Boolean.parseBoolean(p.getProperty("autoStart", "false"));
            claimOn = Boolean.parseBoolean(p.getProperty("claimOn", "true"));
            bitsAlerts = Boolean.parseBoolean(p.getProperty("bitsAlerts", "true"));
            subAlerts = Boolean.parseBoolean(p.getProperty("subAlerts", "true"));
            raidAlerts = Boolean.parseBoolean(p.getProperty("raidAlerts", "true"));
            paymentFx = Boolean.parseBoolean(p.getProperty("paymentFx", "true"));
            auctionStack = Boolean.parseBoolean(p.getProperty("auctionStack", "false"));
            taxOnIn = Boolean.parseBoolean(p.getProperty("taxOnIn", "true"));
            taxOnOut = Boolean.parseBoolean(p.getProperty("taxOnOut", "true"));
            claimSeconds = (int) num(p, "claimSeconds", 30);
            claimSay = Boolean.parseBoolean(p.getProperty("claimSay", "true"));
            needValue = Boolean.parseBoolean(p.getProperty("needValue", "true"));
            podium = Boolean.parseBoolean(p.getProperty("podium", "true"));
            threeD = Boolean.parseBoolean(p.getProperty("threeD", "true"));
            realWorld = Boolean.parseBoolean(p.getProperty("realWorld", "false"));
            split(p.getProperty("tabOrder"), tabOrder);
            auctionSeconds = (int) num(p, "auctionSeconds", 120);
            smallWin = num(p, "smallWin", 1e8);
            bigWin = num(p, "bigWin", 5e8);
            nukeWin = num(p, "nukeWin", 1e9);
            profitFancy = Boolean.parseBoolean(p.getProperty("profitFancy", "true"));
            profitGraph = Boolean.parseBoolean(p.getProperty("profitGraph", "true"));
            profitInOut = Boolean.parseBoolean(p.getProperty("profitInOut", "true"));
            profitFrame = (int) num(p, "profitFrame", 1);
            profitTitle = p.getProperty("profitTitle", profitTitle);
            accentRgb = (int) num(p, "accentRgb", accentRgb);
            payRgb = (int) num(p, "payRgb", payRgb);
            nameRgb = (int) num(p, "nameRgb", nameRgb);
            priceRgb = (int) num(p, "priceRgb", priceRgb);
            split(p.getProperty("tabRgb"), tabRgb);
            split(p.getProperty("soundPick"), soundPick);
            split(p.getProperty("soundPitch"), soundPitch);
            split(p.getProperty("menuStyle"), menuStyle);
            joinCommand = p.getProperty("joinCommand", joinCommand);
            split(p.getProperty("tabColor"), tabColor);
            payMin = payNumber * Math.pow(1000, payUnit);
            taxPercent = num(p, "taxPercent", 2);
            hideUnit = (int) num(p, "hideUnit", 0);
            hideNumber = num(p, "hideNumber", num(p, "hideUnder", 0));
            hideUnder = hideNumber * Math.pow(1000, hideUnit);
            timerSeconds = (int) num(p, "timerSeconds", 300);
            entrySeconds = (int) num(p, "entry", 60);
            gameSeconds = (int) num(p, "game", 10);
            maxEntries = (int) num(p, "max", 0);
            joinMode = (int) num(p, "mode", 0);
            theme = (int) num(p, "theme", 0);
            opacity = (int) num(p, "opacity", 80);
                        racers = Math.min(8, (int) num(p, "racers", 8));
            winSound = Boolean.parseBoolean(p.getProperty("winSound", "true"));
            paySound = Boolean.parseBoolean(p.getProperty("paySound", "false"));
            confetti = Boolean.parseBoolean(p.getProperty("confetti", "true"));
            bars = Boolean.parseBoolean(p.getProperty("bars", "true"));
            menuName = p.getProperty("menuName", menuName);
            winText = p.getProperty("winText", winText);
            for (int i = 0; i < BOXES.length; i++) {
                String[] v = p.getProperty("box" + i, bx[i] + "," + by[i] + "," + shown[i]).split(",");
                bx[i] = Float.parseFloat(v[0]);
                by[i] = Float.parseFloat(v[1]);
                shown[i] = Boolean.parseBoolean(v[2]);
                if (v.length > 3) bs[i] = Float.parseFloat(v[3]);
            }
            if (day.equals(p.getProperty("day"))) {
                earned = num(p, "earned", 0);
                spent = num(p, "spent", 0);
                tax = num(p, "tax", 0);
            }
        } catch (Exception e) { /* first launch */ }
    }

    record Btn(int x, int y, int w, int h, String label, int color, Runnable action) {
        Btn(int x, int y, int w, String label, int color, Runnable action) { this(x, y, w, 18, label, color, action); }
        boolean over(double mx, double my) { return mx >= x && mx < x + w && my >= y && my < y + h; }
    }

    static class Menu extends Animated {
        private static int tab = 0, scroll, category;
        // 2 and 11 are unused: entry settings live on Games, profit switches on Money
        private static final String[] TABS = {"Games", "Auction", "", "Money", "Screen", "Twitch", "Theme", "Sounds",
                "Cutscene", "Messages", "Timer", "Controls", "Animations"};
        private static final Item[] ICONS = {Items.CHEST, Items.GOLD_INGOT, Items.PAPER, Items.EMERALD, Items.ITEM_FRAME,
                Items.NAME_TAG, Items.DIAMOND, Items.NOTE_BLOCK, Items.FIREWORK_ROCKET, Items.PAPER, Items.CLOCK,
                Items.LEVER, Items.ENDER_PEARL};
        private static final Game[] GAMES = {Game.WHEEL, Game.LAST, Game.BALLOON, Game.HOLD, Game.RACE, Game.DUCK,
                Game.ROCKET, Game.LAVA, Game.BOMB, Game.CHESTS, Game.GUESS, Game.MATH, Game.PVP};
        private static final Map<Integer, Show> previews = new HashMap<>();
        private static final int DARK = 0xFF26263A, GREEN = 0xFF12653F, RED = 0xFF7A2030;

        private record Text(String text, int x, int y, boolean line) {}
        private record Field(EditBox box, Consumer<String> apply) {}

        private final List<Btn> buttons = new ArrayList<>();
        private final List<Field> fields = new ArrayList<>();
        private final List<Text> texts = new ArrayList<>();
        private int px, py, cur, dragTab = -1;
        private double dragStart;

        Menu() { super(Component.literal("Streamer menu"), 0); }

        // ----- building blocks; anything scrolled out of view is simply not added
        private boolean visible(int top, int high) { return top >= py + 28 && top + high <= py + 248; }
        private int at() { return py + 30 + cur - scroll; }

        private void section(String name) {
            if (visible(at(), 10)) texts.add(new Text(name, px + 98, at() + 1, true));
            cur += 14;
        }

        private void btn(int x, int y, int w, String label, int color, Runnable action) {
            if (visible(y, 17)) buttons.add(new Btn(x, y, w, 17, label, color, () -> {
                read();
                action.run();
                save();
                if (Minecraft.getInstance().gui.screen() == this) rebuildWidgets();
            }));
        }

        private void full(String label, int color, Runnable action) {
            btn(px + 98, at(), 336, label, color, action);
            cur += 20;
        }

        private void pair(String a, int ac, Runnable aa, String b, int bc, Runnable ba) {
            btn(px + 98, at(), 166, a, ac, aa);
            btn(px + 268, at(), 166, b, bc, ba);
            cur += 20;
        }

        private void flag(int i, String name, boolean on, Runnable change) {
            btn(px + 98 + i % 2 * 170, at(), 166, name + ": " + (on ? "ON" : "OFF"), on ? GREEN : DARK, change);
        }

        private EditBox box(int x, int y, int w, String value, Consumer<String> apply) {
            EditBox e = new EditBox(font, x, y, w, 17, Component.literal("value"));
            e.setMaxLength(64);
            e.setValue(value);
            fields.add(new Field(e, apply));
            return addRenderableWidget(e);
        }

        private void field(String label, String value, Consumer<String> apply) { field(label, value, apply, 218); }

        private void field(String label, String value, Consumer<String> apply, int wide) {
            if (visible(at(), 17)) {
                texts.add(new Text(label, px + 98, at() + 5, false));
                box(px + 216, at(), wide, value, apply);
            }
            cur += 21;
        }

        private void colorButton(String name, int rgb, IntConsumer set) {
            int y = at();
            full(name, 0xFF000000 | (rgb >> 1) & 0xFF7F7F7F, () -> Minecraft.getInstance().gui.setScreen(new ColorPicker(name, rgb, set)));
            if (visible(y, 17)) texts.add(new Text("\u2588\u2588", px + 410, y + 5, false));
        }

        private void read() {
            for (Field f : fields) f.apply().accept(f.box().getValue().trim());
        }

        private static int whole(String text, int min, int fallback) {
            try { return Math.max(min, Integer.parseInt(text)); }
            catch (NumberFormatException e) { return fallback; }
        }

        @Override
        protected void init() {
            buttons.clear();
            fields.clear();
            texts.clear();
            px = width / 2 - 220;
            py = height / 2 - 125;
            cur = 0;
            for (int k = 0; k <= tabOrder.length; k++) {
                boolean screen = k == tabOrder.length;
                int t = screen ? 4 : tabOrder[k];
                int rgb = tabRgb[t], shade = 0xFF000000 | (rgb >> 1) & 0x7F7F7F;
                // the category list is clicked and dragged by the menu itself
                buttons.add(new Btn(px + 6, screen ? py + 217 : py + 30 + k * 17, 86, screen ? 28 : 15,
                        screen ? "SCREEN" : TABS[t], t == tab ? shade : (shade & 0x00FFFFFF) | 0x70000000,
                        screen ? () -> { read(); tab = 4; scroll = 0; rebuildWidgets(); } : () -> { }));
            }
            buttons.add(new Btn(px + 380, py + 4, 54, "Close", RED, this::onClose));
            switch (tab) {
                case 0 -> games();
                case 1 -> auction();
                case 3 -> money();
                case 4 -> {
                    section("SCREEN LAYOUT");
                    full("Move, resize and hide screen boxes", GREEN, () -> Minecraft.getInstance().gui.setScreen(new Editor()));
                }
                case 5 -> {
                    section("TWITCH CHAT");
                    field("Channel", channel, v -> channel = v);
                    field("Join command", joinCommand, v -> { if (!v.isEmpty() && !v.contains(" ")) joinCommand = v; });
                    full("Connect Twitch", 0xFF5B2A99, Mod::connect);
                    section("ALERTS");
                    full("Bits alerts: " + (bitsAlerts ? "ON" : "OFF"), bitsAlerts ? GREEN : DARK, () -> bitsAlerts = !bitsAlerts);
                    full("Sub alerts: " + (subAlerts ? "ON" : "OFF"), subAlerts ? GREEN : DARK, () -> subAlerts = !subAlerts);
                    full("Raid alerts: " + (raidAlerts ? "ON" : "OFF"), raidAlerts ? GREEN : DARK, () -> raidAlerts = !raidAlerts);
                    section("WINNER MUST CLAIM");
                    full("Claim in chat: " + (claimOn ? "ON" : "OFF"), claimOn ? GREEN : DARK, () -> claimOn = !claimOn);
                    field("Time to claim", "" + claimSeconds, v -> claimSeconds = parseTime(v, 5, claimSeconds));
                    full("Say it in server chat: " + (claimSay ? "ON" : "OFF"), claimSay ? GREEN : DARK, () -> claimSay = !claimSay);
                    section("CHAT IN GAME");
                    full("Chat box: " + (shown[8] ? "ON" : "OFF"), shown[8] ? GREEN : DARK, () -> shown[8] = !shown[8]);
                    section("TEST ALERTS  (bits and subs)");
                    pair("1 bit", DARK, () -> { bits("Tester", 1); onClose(); }, "500 bits", DARK, () -> { bits("Tester", 500); onClose(); });
                    pair("5000 bits", RED, () -> { bits("Tester", 5000); onClose(); }, "New sub", DARK, () -> { celebrate(2, "Tester", "NEW SUB!", 0xAA66FF); onClose(); });
                }
                case 6 -> theme();
                case 7 -> sounds();
                case 8 -> {
                    section("CUTSCENES");
                    full("Confetti: " + (confetti ? "ON" : "OFF"), DARK, () -> confetti = !confetti);
                    full("Top 3 podium: " + (podium ? "ON" : "OFF"), DARK, () -> podium = !podium);
                    full("Real world builds: " + (realWorld ? "ON" : "OFF"), realWorld ? GREEN : DARK, () -> realWorld = !realWorld);
                    full("3D games: " + (threeD ? "ON" : "OFF"), DARK, () -> threeD = !threeD);
                    full("Cinema bars: " + (bars ? "ON" : "OFF"), DARK, () -> bars = !bars);
                }
                case 9 -> {
                    section("WINNER MESSAGE  ({name} and {prize})");
                    field("Winner text", winText, v -> winText = v);
                    full("Save", GREEN, () -> { });
                }
                case 10 -> {
                    section("COUNTDOWN");
                    field("Time (90 or 5m)", timerSeconds % 60 == 0 ? timerSeconds / 60 + "m" : "" + timerSeconds, v -> {
                        String t = v.toLowerCase(Locale.ROOT);
                        timerSeconds = parseTime(t, 1, timerSeconds);
                    });
                    pair("Start timer", GREEN, () -> {
                        timerFrozen = false;
                        timerTotal = timerSeconds * 1000L;
                        timerEnd = System.currentTimeMillis() + timerTotal;
                        onClose();
                    }, "Stop timer", RED, () -> { timerEnd = 0; timerFrozen = false; });
                    section("CONTROLS");
                    times(at(), 1);
                }
                case 11 -> controls();
                default -> animationsPage();
            }
            scroll = Math.max(0, tab == 0 ? scroll : Math.min(scroll, Math.max(0, cur - 214)));
        }

        private int listening = -1;

        private void controls() {
            section("KEYBINDS  (click one, then press a key)");
            for (int i = 0; i < binds.size(); i++) {
                int index = i, y = at();
                KeyMapping key = binds.get(i).key();
                String bound = listening == i ? "> press a key <" : key.isUnbound() ? "NOT BOUND" : key.getTranslatedKeyMessage().getString();
                btn(px + 98, y, 228, key.getName() + ": " + bound, listening == i ? 0xFF8A6A12 : DARK, () -> listening = index);
                btn(px + 330, y, 50, "Unbind", RED, () -> setKey(key, InputConstants.UNKNOWN));
                btn(px + 384, y, 50, "Reset", DARK, () -> setKey(key, key.getDefaultKey()));
                cur += 20;
            }
        }

        private void setKey(KeyMapping key, InputConstants.Key value) {
            key.setKey(value);
            KeyMapping.resetMapping();
            Minecraft.getInstance().options.save();
            listening = -1;
        }

        private void times(int y, int which) {
            int[] change = {-60, -30, -10, 0, 10, 30, 60};
            boolean held = which == 1 ? timerFrozen : which == 2 ? auctionFrozen : frozen;
            String[] label = {"-1m", "-30s", "-10s", held ? "Play" : "Pause", "+10s", "+30s", "+1m"};
            for (int i = 0; i < change.length; i++) {
                int seconds = change[i];
                btn(px + 98 + i * 48, y, 46, label[i], seconds == 0 ? 0xFF8A6A12 : DARK, () -> {
                    if (seconds != 0) addTime(seconds * 1000L, which);
                    else pauseTime(which);
                });
            }
            cur += 20;
        }

        // ----- games, with the entry settings down the side
        private static int count() { return GAMES.length + SPRINTS.length + HAZARDS.length; }
        private static int rows() { return (count() + 1) / 2; }

        private static Game gameOf(int i) {
            if (i < GAMES.length) return GAMES[i];
            return i < GAMES.length + SPRINTS.length ? Game.SPRINT : Game.HAZARD;
        }

        private static int variantOf(int i) { return i < GAMES.length ? 0 : (i - GAMES.length) % SPRINTS.length; }

        private static String nameOf(int i) {
            String[] first = {"Spin Wheel", "Last Standing", "Balloon Pop", "Balloon Hold", "Horse Race", "Duck Race",
                    "Rocket Race", "Floor is Lava", "Bomb Pass", "Chests", "Number Guess", "Math Race", "PvP Battle"};
            if (i < first.length) return first[i];
            return i < GAMES.length + SPRINTS.length ? SPRINTS[i - GAMES.length] : HAZARDS[i - GAMES.length - SPRINTS.length];
        }

        private void games() {
            scroll = Math.max(0, Math.min(rows() - 2, scroll));
            for (int k = 0; k < 4 && scroll * 2 + k < count(); k++) {
                int index = scroll * 2 + k, x = px + 98 + k % 2 * 111, y = py + 30 + k / 2 * 79;
                Runnable go = () -> { read(); variant = variantOf(index); start(gameOf(index)); onClose(); };
                buttons.add(new Btn(x, y, 108, 62, "", 0, go));
                buttons.add(new Btn(x, y + 63, 108, 14, nameOf(index), 0xFF000000 | (tabRgb[index % tabRgb.length] >> 1) & 0x7F7F7F, go));
            }
            btn(px + 209, py + 192, 108, "Start closed", GREEN, () -> { if (closed) { startClosed(); onClose(); } });
            btn(px + 98, py + 192, 108, "Stop giveaway", RED, () -> {
                game = Game.NONE;
                closed = false;
                frozen = false;
                onClose();
            });
            // entry panel on the right
            String[] names = {"Prize", "Entry seconds", "Game seconds", "Max entries (0=any)"};
            String[] values = {prize, "" + entrySeconds, "" + gameSeconds, "" + maxEntries};
            List<Consumer<String>> set = List.of(v -> prize = v, v -> entrySeconds = parseTime(v, 5, entrySeconds),
                    v -> gameSeconds = parseTime(v, 3, gameSeconds), v -> maxEntries = whole(v, 0, maxEntries));
            for (int i = 0; i < 4; i++) {
                texts.add(new Text(names[i], px + 328, py + 30 + i * 34, false));
                box(px + 328, py + 40 + i * 34, 106, values[i], set.get(i));
            }
            String[] modes = {"Join: pay", "Join: Twitch", "Join: both"};
            btn(px + 328, py + 176, 106, modes[joinMode], GREEN, () -> joinMode = next(joinMode, 3));
            btn(px + 328, py + 195, 106, "Auto start: " + (autoStart ? "ON" : "OFF"), DARK, () -> autoStart = !autoStart);
            times(py + 228, 0);
        }

        private void auction() {
            section("ITEM");
            full("Item: " + (picked.isEmpty() ? "click to choose" : picked.getHoverName().getString()), DARK,
                    () -> Minecraft.getInstance().gui.setScreen(new Picker()));
            field("How many", "" + pickedCount, v -> pickedCount = whole(v, 1, pickedCount));
            field("Custom name", customName, v -> customName = v);
            section("BIDDING");
            field("Start price", compact(startPrice), v -> { if (amount(v) > 0) startPrice = amount(v); });
            field("Auction time (10m)", "" + auctionSeconds, v -> auctionSeconds = parseTime(v, 5, auctionSeconds));
            field("Value (0 = none)", compact(auctionValue), v -> auctionValue = amount(v));
            full("Stack payments: " + (auctionStack ? "ON" : "OFF"), DARK, () -> auctionStack = !auctionStack);
            full("Must set a value: " + (needValue ? "ON" : "OFF"), DARK, () -> needValue = !needValue);
            pair("Start auction", GREEN, () -> { startAuction(); onClose(); },
                    "Stop auction", RED, Mod::stopAuction);
            section("TIME");
            times(at(), 2);
            section("LOOK");
            full("Bidder armor: " + ARMOR_NAMES[armor], DARK, () -> armor = next(armor, ARMOR_NAMES.length));
        }

        // ----- money and profit in one scrolling page
        private void unitField(String label, double number, Consumer<String> apply, int unit, Runnable next) {
            int y = at();
            field(label, compact(number), apply, 172);
            String[] units = {"-", "K", "M", "B", "T"};
            if (visible(y, 17)) btn(px + 392, y, 42, units[unit], 0xFF8A6A12, () -> {
                next.run();
                hideUnder = hideNumber * Math.pow(1000, hideUnit);
                payMin = payNumber * Math.pow(1000, payUnit);
            });
        }

        private void money() {
            section("WHAT COUNTS AS PROFIT");
            flag(0, "/sell", countSell, () -> countSell = !countSell);
            flag(1, "/order", countOrder, () -> countOrder = !countOrder);
            cur += 20;
            flag(0, "AH sales", countAh, () -> countAh = !countAh);
            flag(1, "AH buys", countBuy, () -> countBuy = !countBuy);
            cur += 20;
            flag(0, "Paid to me", countIn, () -> countIn = !countIn);
            flag(1, "I pay", countOut, () -> countOut = !countOut);
            cur += 20;
            section("PROFIT COUNTER");
            field("Tax % when you pay", "" + taxPercent, v -> {
                try { taxPercent = Double.parseDouble(v); } catch (NumberFormatException e) { /* keep */ }
            });
            pair(paused ? "Resume counting" : "Pause counting", DARK, Mod::togglePause, "Reset today", RED, Mod::resetMoney);
            section("PAYMENTS IN CHAT");
            unitField("Hide payments under", hideNumber, v -> {
                hideNumber = amount(v);
                hideUnder = hideNumber * Math.pow(1000, hideUnit);
            }, hideUnit, () -> hideUnit = next(hideUnit, 5));
            section("CONFIRM MENU");
            full("Confirm menu: " + (payConfirm ? "ON" : "OFF"), payConfirm ? GREEN : DARK, () -> payConfirm = !payConfirm);
            unitField("Ask when paying over", payNumber, v -> {
                payNumber = amount(v);
                payMin = payNumber * Math.pow(1000, payUnit);
            }, payUnit, () -> payUnit = next(payUnit, 5));
            colorButton("Confirm menu color", payRgb, c -> payRgb = c);
            pair("Menu size: " + paySize + "%", DARK, () -> paySize = 75 + next((paySize - 75) / 25, 4) * 25,
                    "Preview confirm", DARK, () -> Minecraft.getInstance().gui.setScreen(new Confirm("pay " + Minecraft.getInstance().getUser().getName() + " 1b")));
            section("PROFIT BOX");
            field("Title", profitTitle, v -> profitTitle = v);
            section("TAX IN CHAT");
            full("Tax on money paid to me: " + (taxOnIn ? "ON" : "OFF"), DARK, () -> taxOnIn = !taxOnIn);
            full("Tax on money I pay: " + (taxOnOut ? "ON" : "OFF"), DARK, () -> taxOnOut = !taxOnOut);
            section("BIG PAYMENT EFFECTS  (like 100m, 1b)");
            full("Big payment effects: " + (paymentFx ? "ON" : "OFF"), paymentFx ? GREEN : DARK, () -> paymentFx = !paymentFx);
            field("Confetti from", compact(smallWin), v -> { if (amount(v) > 0) smallWin = amount(v); });
            field("Huge from", compact(bigWin), v -> { if (amount(v) > 0) bigWin = amount(v); });
            field("NUKE from", compact(nukeWin), v -> { if (amount(v) > 0) nukeWin = amount(v); });
            pair("Test confetti", DARK, () -> { celebrate(1, "+" + fmt(smallWin), "BIG PAYMENT!", 0x55FF55); onClose(); },
                    "Test huge", DARK, () -> { celebrate(2, "+" + fmt(bigWin), "HUGE PAYMENT!", 0x55FF55); onClose(); });
            full("Test NUKE", RED, () -> { celebrate(3, "+" + fmt(nukeWin), "NUKE!", 0x55FF55); onClose(); });
            section("LAST MONEY MESSAGES");
            for (String line : seen) {
                if (visible(at(), 9)) texts.add(new Text(font.plainSubstrByWidth(line, 336), px + 98, at(), false));
                cur += 11;
            }
        }

        private void theme() {
            section("LOOK  (neon colors)");
            field("Menu title", menuName, v -> menuName = v);
            colorButton("Main color", accentRgb, c -> accentRgb = c);
            colorButton("Winner name color", nameRgb, c -> nameRgb = c);
            colorButton("Price color", priceRgb, c -> priceRgb = c);
            full("Box darkness: " + opacity + "%", DARK, () -> opacity = 40 + next((opacity - 40) / 20, 4) * 20);
            section("CATEGORIES  (drag them on the left)");
            full("Category: " + TABS[category], DARK, () -> {
                int i = 0;
                while (i < tabOrder.length && tabOrder[i] != category) i++;
                category = tabOrder[next(i, tabOrder.length)];
            });
            colorButton("Category color", tabRgb[category], c -> tabRgb[category] = c);
            colorButton("Screen button color", tabRgb[4], c -> tabRgb[4] = c);
        }

        private void sounds() {
            section("SOUNDS  (click to switch, > to listen)");
            for (int i = 0; i < EVENTS.length; i++) {
                int slot = i, y = at();
                btn(px + 98, y, 112, EVENTS[i] + (soundOn(i) ? "" : " (off)"), soundOn(i) ? GREEN : DARK, () -> toggleSound(slot));
                btn(px + 212, y, 130, LIBRARY[Math.floorMod(soundPick[i], LIBRARY.length)][0], 0xFF2A3F6A, () -> {
                    soundPick[slot] = next(soundPick[slot], LIBRARY.length);
                    preview(slot);
                });
                btn(px + 344, y, 62, "Pitch " + soundPitch[i] / 100.0, DARK, () -> {
                    soundPitch[slot] = 60 + next((soundPitch[slot] - 60) / 20, 8) * 20;
                    preview(slot);
                });
                if (visible(y, 17)) buttons.add(new Btn(px + 408, y, 26, 17, ">", 0xFF2F6FB0, () -> preview(slot)));
                cur += 20;
            }
        }

        private void animationsPage() {
            section("MENU STYLE FOR EACH MENU");
            for (int i = 0; i < MENU_NAMES.length; i++) {
                int menu = i;
                full(MENU_NAMES[i] + " style: " + STYLE_NAMES[menuStyle[i]], DARK,
                        () -> menuStyle[menu] = next(menuStyle[menu], STYLE_NAMES.length));
            }
            section("SWITCHES");
            flag(0, "All animations", animations, () -> animations = !animations);
            flag(1, "Menu open", animOpen, () -> animOpen = !animOpen);
            cur += 20;
            flag(0, "Menu close", animClose, () -> animClose = !animClose);
            flag(1, "Start intro", animIntro, () -> animIntro = !animIntro);
            cur += 20;
            flag(0, "Winner", animWinner, () -> animWinner = !animWinner);
            flag(1, "Big payment", animMoney, () -> animMoney = !animMoney);
            cur += 20;
            flag(0, "Join pop-up", animPopup, () -> animPopup = !animPopup);
            cur += 20;
        }

        @Override
        public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
            begin(g);
            long now = System.currentTimeMillis();
            neon(g, px - 2, py - 2, 444, 254, accentRgb);
            rounded(g, px, py, 440, 250, 0xFF10101A);
            g.fillGradient(px + 2, py + 2, px + 438, py + 23, 0x70000000 | accentRgb, 0x10000000);
            for (int i = 0; i < 24; i++) {
                int dx = px + 96 + (i * 67) % 338, dy = py + 244 - (int) ((now / 40 + i * 41) % 214);
                g.fill(dx, dy, dx + 2, dy + 2, 0x50000000 | tabRgb[i % tabRgb.length]);
            }
            g.fill(px + 94, py + 26, px + 95, py + 246, accent());
            g.fill(px + 4, py + 24, px + 436, py + 26, accent());
            int bob = (int) (Math.sin(now / 220.0) * 2);
            g.item(new ItemStack(Items.TURTLE_HELMET), px + 7, py + 4 + bob);
            g.text(font, menuName, px + 27, py + 9, accent(), true);
            g.item(new ItemStack(Items.CHEST), px + 31 + font.width(menuName), py + 4 - bob);
            g.text(font, TABS[tab].isEmpty() ? "" : TABS[tab], px + 300, py + 9, 0xFFFFFFFF, true);
            for (Btn b : buttons) {
                rounded(g, b.x(), b.y(), b.w(), b.h(), b.color());
                if (b.over(mouseX, mouseY)) {
                    rounded(g, b.x(), b.y(), b.w(), b.h(), 0x30FFFFFF);
                    g.fill(b.x() + 3, b.y() + b.h() - 2, b.x() + b.w() - 3, b.y() + b.h() - 1, accent());
                }
                g.centeredText(font, b.label(), b.x() + b.w() / 2, b.y() + (b.h() - 8) / 2, 0xFFFFFFFF);
            }
            for (Text t : texts) {
                // the colour swatches take the colour of the button they sit on
                int color = t.line() ? accent() : 0xFFFFFFFF;
                if (t.text().startsWith("\u2588"))
                    for (Btn b : buttons)
                        if (b.y() == t.y() - 5 && b.w() == 336)
                            color = 0xFF000000 | (b.color() & 0x7F7F7F) << 1;
                g.text(font, t.text(), t.x(), t.y(), color, true);
                if (t.line()) g.fill(t.x() + font.width(t.text()) + 6, t.y() + 4, px + 434, t.y() + 5, 0x80000000 | accentRgb);
            }
            for (int k = 0; k < tabOrder.length; k++) {
                g.pose().pushMatrix();
                g.pose().translate(px + 8, py + 31 + k * 17 - (tabOrder[k] == tab ? (int) Math.abs(Math.sin(now / 200.0) * 2) : 0));
                g.pose().scale(0.75f, 0.75f);
                g.item(new ItemStack(ICONS[tabOrder[k]]), 0, 0);
                g.pose().popMatrix();
            }
            if (tab == 0) drawGames(g, now);
            if (dragTab >= 0 && Math.abs(mouseY - dragStart) > 4) {
                int slot = Math.max(0, Math.min(tabOrder.length - 1, (mouseY - py - 30) / 17));
                g.fill(px + 4, py + 29 + slot * 17, px + 94, py + 31 + slot * 17, 0xFFFFFFFF);
                rounded(g, px + 10, mouseY - 7, 86, 15, 0xB0000000 | (tabRgb[dragTab] >> 1) & 0x7F7F7F);
                g.pose().pushMatrix();
                g.pose().translate(px + 12, mouseY - 6);
                g.pose().scale(0.75f, 0.75f);
                g.item(new ItemStack(ICONS[dragTab]), 0, 0);
                g.pose().popMatrix();
                g.centeredText(font, TABS[dragTab], px + 53, mouseY - 3, 0xFFFFFFFF);
            }
            super.extractRenderState(g, mouseX, mouseY, delta);
            end(g);
        }

        private void drawGames(GuiGraphicsExtractor g, long now) {
            int bar = 156 * 2 / rows();
            int top = py + 30 + (156 - bar) * scroll / Math.max(1, rows() - 2);
            g.fill(px + 320, py + 30, px + 323, py + 186, 0x40FFFFFF);
            g.fill(px + 320, top, px + 323, top + bar, accent());
            for (int k = 0; k < 4 && scroll * 2 + k < count(); k++) {
                int index = scroll * 2 + k, x = px + 98 + k % 2 * 111, y = py + 30 + k / 2 * 79;
                Game type = gameOf(index);
                if (type == Game.GUESS || type == Game.MATH) {
                    rounded(g, x, y, 108, 62, 0xFF24243A);
                    g.centeredText(font, type == Game.GUESS ? "1 - 100 ?" : "7 x 8 + 3 ?", x + 54, y + 27, accent());
                    continue;
                }
                Show show = previews.computeIfAbsent(index, n -> {
                    variant = variantOf(n);
                    return new Show(gameOf(n), new ArrayList<>(List.of("Alex", "Steve", "Turtle", "You")));
                });
                g.enableScissor(x, y, x + 108, y + 62);
                g.pose().pushMatrix();
                g.pose().translate(x, y);
                g.pose().scale(0.169f, 0.169f);
                show.scene(g, 640, 368, ((now + index * 900) % 14000) / 1000.0 - 1);
                g.pose().popMatrix();
                g.disableScissor();
            }
        }

        private static boolean cycles(String label) {
            for (String[] entry : LIBRARY) if (entry[0].equals(label)) return true;
            return label.contains(": ") && !label.startsWith("Item:") || label.startsWith("Pitch ") || label.matches("[-KMBT]");
        }

        // Enter saves what you typed, and so does closing the menu
        @Override
        public boolean keyPressed(KeyEvent event) {
            if (listening >= 0 && tab == 11) {
                if (event.key() == InputConstants.KEY_ESCAPE) listening = -1;
                else setKey(binds.get(listening).key(), InputConstants.getKey(event));
                rebuildWidgets();
                return true;
            }
            if (event.key() == InputConstants.KEY_RETURN) {
                read();
                save();
                rebuildWidgets();
                return true;
            }
            return super.keyPressed(event);
        }

        @Override
        public void onClose() {
            if (closing == 0) {
                read();
                save();
            }
            super.onClose();
        }

        @Override
        public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
            if (scrollY == 0) return false;
            read();
            for (Btn b : new ArrayList<>(buttons))
                if (tab != 11 && b.over(mouseX, mouseY) && Math.abs(mouseX - b.x() - b.w() / 2.0) < b.w() * 0.45
                        && cycles(b.label())) {
                    dir = scrollY < 0 ? 1 : -1;
                    b.action().run();
                    dir = 1;
                    return true;
                }
            int step = scrollY < 0 ? 1 : -1;
            if (tab == 0) scroll = Math.max(0, Math.min(rows() - 2, scroll + step));
            else scroll = Math.max(0, Math.min(Math.max(0, cur - 214), scroll + step * 20));
            rebuildWidgets();
            return true;
        }

        @Override
        public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
            if (closing != 0) return false;
            if (event.x() >= px + 6 && event.x() < px + 92) {
                int slot = (int) Math.floor((event.y() - py - 30) / 17);
                if (slot >= 0 && slot < tabOrder.length) {
                    dragTab = tabOrder[slot];
                    dragStart = event.y();
                    return true;
                }
            }
            for (Btn b : new ArrayList<>(buttons))
                if (b.over(event.x(), event.y())) { b.action().run(); return true; }
            return super.mouseClicked(event, doubleClick);
        }

        @Override
        public boolean mouseReleased(MouseButtonEvent event) {
            if (dragTab < 0) return super.mouseReleased(event);
            int moved = dragTab;
            dragTab = -1;
            read();
            if (Math.abs(event.y() - dragStart) <= 4) {
                tab = moved;
                scroll = 0;
            } else {
                int to = Math.max(0, Math.min(tabOrder.length - 1, (int) Math.floor((event.y() - py - 30) / 17)));
                List<Integer> order = new ArrayList<>();
                for (int t : tabOrder) if (t != moved) order.add(t);
                order.add(to, moved);
                for (int k = 0; k < tabOrder.length; k++) tabOrder[k] = order.get(k);
            }
            save();
            rebuildWidgets();
            return true;
        }

        @Override
        public boolean isPauseScreen() { return false; }
    }

    /** Pick any colour from a wheel. */
    static class ColorPicker extends Animated {
        private final String name;
        private final IntConsumer set;
        private int current;
        private boolean dragging;

        ColorPicker(String name, int current, IntConsumer set) {
            super(Component.literal(name), 4);
            this.name = name;
            this.current = current;
            this.set = set;
        }

        @Override
        public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
            begin(g);
            int cx = width / 2, cy = height / 2;
            neon(g, cx - 90, cy - 108, 180, 216, current);
            rounded(g, cx - 88, cy - 106, 176, 212, 0xFF10101A);
            g.centeredText(font, name, cx, cy - 100, 0xFF000000 | current);
            for (int dy = -68; dy <= 68; dy += 2)
                for (int dx = -68; dx <= 68; dx += 2) {
                    double far = Math.sqrt(dx * dx + dy * dy);
                    if (far > 68) continue;
                    float hue = (float) (Math.atan2(dy, dx) / (Math.PI * 2));
                    g.fill(cx + dx, cy - 14 + dy, cx + dx + 2, cy - 14 + dy + 2,
                            java.awt.Color.HSBtoRGB(hue, (float) (far / 68), 1f));
                }
            float[] hsb = java.awt.Color.RGBtoHSB(current >> 16 & 255, current >> 8 & 255, current & 255, null);
            int mx = cx + (int) (Math.cos(hsb[0] * Math.PI * 2) * hsb[1] * 68), my = cy - 14 + (int) (Math.sin(hsb[0] * Math.PI * 2) * hsb[1] * 68);
            rounded(g, mx - 6, my - 6, 13, 13, 0xFF000000);
            rounded(g, mx - 5, my - 5, 11, 11, 0xFFFFFFFF);
            rounded(g, mx - 3, my - 3, 7, 7, 0xFF000000 | current);
            neon(g, cx - 40, cy + 62, 80, 12, current);
            rounded(g, cx - 40, cy + 82, 80, 18, 0xFF12653F);
            g.centeredText(font, "Done", cx, cy + 87, 0xFFFFFFFF);
            end(g);
        }

        private boolean pick(double mx, double my) {
            double dx = mx - width / 2.0, dy = my - (height / 2.0 - 14), far = Math.sqrt(dx * dx + dy * dy);
            if (far > 72 && !dragging) return false;
            float hue = (float) (Math.atan2(dy, dx) / (Math.PI * 2));
            current = java.awt.Color.HSBtoRGB(hue, (float) Math.min(1, far / 68), 1f) & 0xFFFFFF;
            set.accept(current);
            return true;
        }

        @Override
        public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
            if (Math.abs(event.x() - width / 2.0) < 40 && event.y() >= height / 2.0 + 82 && event.y() < height / 2.0 + 100) {
                save();
                Minecraft.getInstance().gui.setScreen(new Menu());
                return true;
            }
            dragging = pick(event.x(), event.y());
            return dragging;
        }

        @Override
        public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
            if (dragging) pick(event.x(), event.y());
            return dragging;
        }

        @Override
        public boolean mouseReleased(MouseButtonEvent event) {
            dragging = false;
            save();
            return true;
        }

        @Override
        public void removed() { save(); }

        @Override
        public boolean isPauseScreen() { return false; }
    }

    /** Every item in the game, with a search box. Scroll for more. */
    static class Picker extends Animated {
        private static final int COLS = 14, ROWS = 7, CELL = 22;
        private final List<ItemStack> all = new ArrayList<>(), found = new ArrayList<>();
        private String query = "";
        private int scroll;

        Picker() { super(Component.literal("Choose an item"), 3); }

        private int gridX() { return width / 2 - COLS * CELL / 2; }
        private int gridY() { return height / 2 - ROWS * CELL / 2 + 8; }

        @Override
        protected void init() {
            all.clear();
            for (Item item : BuiltInRegistries.ITEM) {
                ItemStack stack = new ItemStack(item);
                if (!stack.isEmpty()) all.add(stack);
            }
            EditBox search = new EditBox(font, gridX(), gridY() - 24, COLS * CELL, 18, Component.literal("Search"));
            search.setHint(Component.literal("Search, like spawner or netherite"));
            search.setValue(query);
            search.setResponder(text -> { query = text; filter(); });
            addRenderableWidget(search);
            setInitialFocus(search);
            filter();
        }

        private void filter() {
            found.clear();
            scroll = 0;
            String q = query.toLowerCase(Locale.ROOT).trim();
            for (ItemStack stack : all)
                if (stack.getHoverName().getString().toLowerCase(Locale.ROOT).contains(q)) found.add(stack);
        }

        private int indexAt(double mx, double my) {
            int col = (int) Math.floor((mx - gridX()) / CELL), row = (int) Math.floor((my - gridY()) / CELL);
            if (col < 0 || col >= COLS || row < 0 || row >= ROWS) return -1;
            int i = (row + scroll) * COLS + col;
            return i < found.size() ? i : -1;
        }

        @Override
        public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
            begin(g);
            rounded(g, gridX() - 8, gridY() - 30, COLS * CELL + 16, ROWS * CELL + 50, accent());
            rounded(g, gridX() - 6, gridY() - 28, COLS * CELL + 12, ROWS * CELL + 46, 0xF5141420);
            int hover = indexAt(mouseX, mouseY);
            for (int i = scroll * COLS; i < Math.min(found.size(), (scroll + ROWS) * COLS); i++) {
                int x = gridX() + i % COLS * CELL, y = gridY() + (i / COLS - scroll) * CELL;
                rounded(g, x + 1, y + 1, CELL - 2, CELL - 2, i == hover ? 0x80FFFFFF : 0x30FFFFFF);
                g.item(found.get(i), x + 3, y + 3);
            }
            String label = hover >= 0 ? found.get(hover).getHoverName().getString() : found.size() + " items - scroll for more";
            g.centeredText(font, label, width / 2, gridY() + ROWS * CELL + 5, 0xFFFFFFFF);
            super.extractRenderState(g, mouseX, mouseY, delta);
            end(g);
        }

        @Override
        public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
            int max = Math.max(0, (found.size() + COLS - 1) / COLS - ROWS);
            scroll = Math.max(0, Math.min(max, scroll - (int) Math.signum(scrollY)));
            return true;
        }

        @Override
        public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
            int i = indexAt(event.x(), event.y());
            if (i < 0) return super.mouseClicked(event, doubleClick);
            picked = found.get(i).copy();
            Minecraft.getInstance().gui.setScreen(new Menu());
            return true;
        }

        @Override
        public boolean isPauseScreen() { return false; }
    }

    /** Click a box to pick it up, click again to drop it. The square hides or shows it. */
    static class Editor extends Animated {
        private int held = -1;
        private double grabX, grabY;
        private int sizing = -1;
        private float startSize;
        private double anchorX, anchorY, sideX, sideY, startW, startH;

        Editor() { super(Component.literal("Edit screen boxes"), 2); }

        private int left(int i) { return Math.max(0, Math.min(width - bw[i], (int) (bx[i] * width))); }
        private int top(int i) { return Math.max(0, Math.min(height - bh[i], (int) (by[i] * height))); }

        @Override
        public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
            begin(g);
            if (held >= 0) {
                bx[held] = (float) (Math.max(0, mouseX - grabX) / width);
                by[held] = (float) (Math.max(0, mouseY - grabY) / height);
            }
            if (sizing >= 0) {
                // distance from the fixed corner; going past it just stops at the smallest size
                double grow = Math.max((mouseX - anchorX) * sideX / startW, (mouseY - anchorY) * sideY / startH);
                double size = Math.max(0.5, Math.min(3, startSize * grow)), f = size / startSize;
                bs[sizing] = (float) size;
                bx[sizing] = (float) (Math.max(0, sideX > 0 ? anchorX : anchorX - startW * f) / width);
                by[sizing] = (float) (Math.max(0, sideY > 0 ? anchorY : anchorY - startH * f) / height);
            }
            for (int i = 0; i < BOXES.length; i++) {
                box(g, i, true);
                int x = squareX(i), y = top(i) + Math.max(0, bh[i] / 2 - 4);
                g.fill(x, y, x + 8, y + 8, shown[i] ? 0xFF2ECC71 : 0xFFE74C3C);
                            }
            g.centeredText(font, "Drag to move, drag a corner to resize. Square = show/hide. Ctrl+Z = undo.", width / 2, height - 20, 0xFFFFFFFF);
            end(g);
        }

        @Override
        public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
            for (int i = BOXES.length - 1; i >= 0; i--) {
                double dx = event.x() - squareX(i), dy = event.y() - top(i) - Math.max(0, bh[i] / 2 - 4);
                if (dx >= 0 && dx < 8 && dy >= 0 && dy < 8) {
                    remember();
                    shown[i] = !shown[i];
                    return true;
                }
            }
            for (int i = BOXES.length - 1; i >= 0; i--) {
                int corner = cornerAt(i, event.x(), event.y());
                if (corner < 0) continue;
                remember();
                sizing = i;
                startSize = bs[i];
                startW = Math.max(1, bw[i]);
                startH = Math.max(1, bh[i]);
                sideX = corner % 2 == 1 ? 1 : -1;
                sideY = corner / 2 == 1 ? 1 : -1;
                anchorX = left(i) + (sideX > 0 ? 0 : bw[i]);
                anchorY = top(i) + (sideY > 0 ? 0 : bh[i]);
                return true;
            }
            for (int i = BOXES.length - 1; i >= 0; i--) {
                double dx = event.x() - left(i), dy = event.y() - top(i);
                if (dx < 0 || dy < 0 || dx >= bw[i] || dy >= bh[i]) continue;
                remember();
                held = i;
                grabX = dx;
                grabY = dy;
                return true;
            }
            return false;
        }

        @Override
        public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
            for (int i = BOXES.length - 1; i >= 0; i--) {
                double dx = mouseX - left(i), dy = mouseY - top(i);
                if (dx < 0 || dy < 0 || dx >= bw[i] || dy >= bh[i]) continue;
                bs[i] = Math.max(0.5f, Math.min(3f, bs[i] + (float) Math.signum(scrollY) * 0.1f));
                save();
                return true;
            }
            return false;
        }

        private final List<float[]> past = new ArrayList<>();

        private int squareX(int i) {
            int beside = left(i) + bw[i] + 4;
            return beside + 8 <= width ? beside : left(i) - 12;
        }

        private void remember() {
            float[] copy = new float[BOXES.length * 4];
            for (int i = 0; i < BOXES.length; i++) {
                copy[i * 4] = bx[i];
                copy[i * 4 + 1] = by[i];
                copy[i * 4 + 2] = bs[i];
                copy[i * 4 + 3] = shown[i] ? 1 : 0;
            }
            past.add(copy);
            if (past.size() > 50) past.remove(0);
        }

        @Override
        public boolean keyPressed(KeyEvent event) {
            if (event.hasControlDown() && event.key() == InputConstants.KEY_Z) {
                if (!past.isEmpty()) {
                    float[] copy = past.remove(past.size() - 1);
                    for (int i = 0; i < BOXES.length; i++) {
                        bx[i] = copy[i * 4];
                        by[i] = copy[i * 4 + 1];
                        bs[i] = copy[i * 4 + 2];
                        shown[i] = copy[i * 4 + 3] == 1;
                    }
                    save();
                }
                return true;
            }
            return super.keyPressed(event);
        }

        private int cornerAt(int i, double mx, double my) {
            for (int corner = 0; corner < 4; corner++)
                if (Math.abs(mx - left(i) - corner % 2 * bw[i]) <= 5 && Math.abs(my - top(i) - corner / 2 * bh[i]) <= 5)
                    return corner;
            return -1;
        }

        @Override
        public boolean mouseReleased(MouseButtonEvent event) {
            held = -1;
            sizing = -1;
            save();
            return true;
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
        private final int style = variant;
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

        private int lastSecond = 99, outs = 0, ticks = 0;
        private long shakeAt;
        private String news = "";

        private double time() {
            double t = (System.currentTimeMillis() - began) / 1000.0 - 3;
            return t > 0 ? t * 10 / gameSeconds : t;
        }

        private boolean elimination() { return type != Game.RACE && type != Game.DUCK && type != Game.ROCKET && type != Game.WHEEL && type != Game.SPRINT; }

        private double outTime(int rank) { return 10 - (rank - 1) * 8.0 / Math.max(1, lanes.size() - 1); }

        @Override
        public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
            double t = time();
            if (sizing) bs[6] = Math.max(0.5f, Math.min(3f, (mouseX - boardX()) / 70f));
            if (dragging) {
                bx[6] = (float) Math.max(0, (mouseX - dragX) / this.width);
                by[6] = (float) Math.max(0, (mouseY - dragY) / this.height);
            }
            int n = lanes.size();
            float zoom = threeD ? (float) Minecraft.getInstance().getWindow().getGuiScale() / 2f : Math.max(1, n / 10f);
            int width = (int) (this.width * 2 * zoom), height = (int) (this.height * 2 * zoom);
            float shake = System.currentTimeMillis() - shakeAt < 300 ? (float) Math.sin(System.currentTimeMillis() / 18.0) * 4 : 0;
            g.pose().pushMatrix();
            g.pose().scale(0.5f / zoom, 0.5f / zoom);
            g.pose().translate(shake, 0);
            scene(g, width, height, t);
            if (threeD) {
                // labels and effects on top go back to the normal text size
                g.pose().popMatrix();
                g.pose().pushMatrix();
                g.pose().scale(0.5f, 0.5f);
                g.pose().translate(shake, 0);
                width = this.width * 2;
                height = this.height * 2;
            }
            if (!threeD && elimination()) for (int i = 0; i < n; i++) {
                int rank = ranked.indexOf(lanes.get(i));
                if (rank == 0) continue;
                double age = t - outTime(rank);
                if (age < 0 || age > 0.8) continue;
                int cx = (i * 2 + 1) * width / (n * 2), cy = height / 2;
                for (int k = 0; k < 24; k++) {
                    int sx = cx + (int) (Math.cos(k * 0.262) * age * 130), sy = cy + (int) (Math.sin(k * 0.262) * age * 130);
                    g.fill(sx, sy, sx + 5, sy + 5, COLORS[k % 8]);
                }
            }
            if (t >= 10.3) for (int b = 0; confetti && b < 7; b++) {
                double phase = (t * 0.7 + b * 0.37) % 1;
                int cx = 60 + (b * 173) % Math.max(1, width - 120), cy = 70 + (b * 97) % Math.max(1, height / 2);
                for (int k = 0; k < 28; k++) {
                    int sx = cx + (int) (Math.cos(k * 0.2244) * phase * 90), sy = cy + (int) (Math.sin(k * 0.2244) * phase * 90 + phase * phase * 30);
                    g.fill(sx, sy, sx + 4, sy + 4, COLORS[(b + k / 4) % 8]);
                }
            }
            String banner = "";
            if (t >= 0 && t < 0.8) banner = "GO!";
            else if (!elimination() && t > 1 && t < 6.5) banner = "WHO WILL WIN?";
            else if (!elimination() && t >= 6.5 && t < 10) banner = "FINAL STRETCH!";
            if (!banner.isEmpty()) {
                g.pose().pushMatrix();
                g.pose().translate(width / 2f, 48);
                float pulse = 3 + (float) Math.abs(Math.sin(System.currentTimeMillis() / 160.0)) * 0.4f;
                g.pose().scale(pulse, pulse);
                g.centeredText(font, banner, 0, 0, 0xFFFFFF55);
                g.pose().popMatrix();
            }
            if (elimination()) {
                int row = 0;
                for (int rank = n - 1; rank > 0; rank--) {
                    double age = t - outTime(rank);
                    if (age < 0 || age > 10.0 / gameSeconds) continue;
                    String note = ranked.get(rank) + " is out";
                    int nx = width - font.width(note) - 16, ny = 66 + row++ * 14;
                    rounded(g, nx - 5, ny - 3, font.width(note) + 10, 13, 0xBB000000);
                    g.text(font, note, nx, ny, 0xFFFF7777, true);
                }
                if (t >= 0 && t < 10) g.text(font, (n - outs) + " left", width - 60, 50, 0xFFFFFFFF, true);
            }
            g.pose().popMatrix();
            drawBoard(g, t);
            if (podium && t >= 11) drawPodium(g);
            if (System.currentTimeMillis() - escAt < 2500)
                g.centeredText(font, "Press ESC again to end it early", this.width / 2, this.height - 30, 0xFFFF5555);
            if (t >= 10.5) reveal();
        }

        // ===== a small 3D engine: points are projected by hand and faces are filled row by row
        private double camA, camH, camD, focus, pitchCos, pitchSin, midX, midY;
        private int viewW, viewH;

        private void camera(int width, int height, double angle, double high, double far) {
            viewW = width;
            viewH = height;
            camA = angle;
            camH = high;
            camD = far;
            double pitch = Math.atan(high / far);
            pitchCos = Math.cos(pitch);
            pitchSin = Math.sin(pitch);
            focus = height * 1.25;
            midX = width / 2.0;
            midY = height * 0.56;
        }

        // text and small details grow with the canvas so they stay readable
        private float ui() { return viewH / 540f; }

        private void label(GuiGraphicsExtractor g, String text, double x, double y, float size, int color) {
            var font = Minecraft.getInstance().font;
            g.pose().pushMatrix();
            g.pose().translate((float) x, (float) y);
            g.pose().scale(size * ui(), size * ui());
            g.centeredText(font, text, 0, 0, color);
            g.pose().popMatrix();
        }

        // world to screen: {x, y, pixels per block, depth}
        private double[] project(double x, double y, double z) {
            double xr = x * Math.cos(camA) - z * Math.sin(camA), zr = x * Math.sin(camA) + z * Math.cos(camA);
            double yy = y - camH, zz = zr + camD;
            double up = yy * pitchCos + zz * pitchSin, depth = Math.max(0.5, -yy * pitchSin + zz * pitchCos);
            return new double[]{midX + focus * xr / depth, midY - focus * up / depth, focus / depth, depth};
        }

        private void polygon(GuiGraphicsExtractor g, double[][] points, int color) {
            double top = Double.MAX_VALUE, bottom = -Double.MAX_VALUE;
            for (double[] p : points) {
                top = Math.min(top, p[1]);
                bottom = Math.max(bottom, p[1]);
            }
            for (int y = (int) Math.max(0, top); y < Math.min(viewH, bottom); y++) {
                double left = Double.MAX_VALUE, right = -Double.MAX_VALUE, row = y + 1;
                for (int i = 0; i < points.length; i++) {
                    double[] a = points[i], b = points[(i + 1) % points.length];
                    if (a[1] == b[1] || row < Math.min(a[1], b[1]) || row > Math.max(a[1], b[1])) continue;
                    double x = a[0] + (b[0] - a[0]) * (row - a[1]) / (b[1] - a[1]);
                    left = Math.min(left, x);
                    right = Math.max(right, x);
                }
                if (right > left) g.fill((int) Math.max(0, Math.round(left)), y, (int) Math.min(viewW, Math.round(right)), y + 1, color);
            }
        }

        private static int shade(int color, double light) {
            int out = color & 0xFF000000;
            for (int s = 0; s <= 16; s += 8) out |= (int) Math.min(255, ((color >> s) & 255) * light) << s;
            return out;
        }

        private static Identifier tex(String block) {
            return Identifier.fromNamespaceAndPath("minecraft", "textures/block/" + block + ".png");
        }

        // corners: top-left, top-right, bottom-left as seen from outside. Faces turned away are skipped.
        private void quad(GuiGraphicsExtractor g, Identifier image, double[] tl, double[] tr, double[] bl,
                int u, int v, int w, int h, int texW, int texH, int color) {
            float ux = (float) (tr[0] - tl[0]) / w, uy = (float) (tr[1] - tl[1]) / w;
            float vx = (float) (bl[0] - tl[0]) / h, vy = (float) (bl[1] - tl[1]) / h;
            if (ux * vy - uy * vx <= 0) return;
            g.pose().pushMatrix();
            g.pose().mul(new Matrix3x2f(ux, uy, vx, vy, (float) tl[0], (float) tl[1]));
            g.blit(RenderPipelines.GUI_TEXTURED, image, 0, 0, u, v, w, h, texW, texH, color);
            g.pose().popMatrix();
        }

        private static int light(int color, double amount) { return shade(color, amount); }

        // one side of a block, tiled so the pixels stay square on long shapes
        private void side(GuiGraphicsExtractor g, Identifier image, double[] a, double[] b, double[] c, int color) {
            int across = (int) Math.max(1, Math.round(Math.sqrt(sq(b[0] - a[0]) + sq(b[1] - a[1]) + sq(b[2] - a[2]))));
            int down = (int) Math.max(1, Math.round(Math.sqrt(sq(c[0] - a[0]) + sq(c[1] - a[1]) + sq(c[2] - a[2]))));
            for (int i = 0; i < across; i++)
                for (int j = 0; j < down; j++) {
                    double[] tl = mix(a, b, c, (double) i / across, (double) j / down);
                    double[] tr = mix(a, b, c, (double) (i + 1) / across, (double) j / down);
                    double[] bl = mix(a, b, c, (double) i / across, (double) (j + 1) / down);
                    quad(g, image, project(tl[0], tl[1], tl[2]), project(tr[0], tr[1], tr[2]), project(bl[0], bl[1], bl[2]),
                            0, 0, 16, 16, 16, 16, color);
                }
        }

        private static double sq(double v) { return v * v; }

        private static double[] mix(double[] a, double[] b, double[] c, double u, double v) {
            return new double[]{a[0] + (b[0] - a[0]) * u + (c[0] - a[0]) * v, a[1] + (b[1] - a[1]) * u + (c[1] - a[1]) * v,
                    a[2] + (b[2] - a[2]) * u + (c[2] - a[2]) * v};
        }

        private void block(GuiGraphicsExtractor g, String name, double x0, double y0, double z0, double x1, double y1, double z1, int tint) {
            Identifier image = tex(name);
            double[] a = {x0, y0, z0}, b = {x1, y0, z0}, c = {x0, y1, z0}, d = {x1, y1, z0};
            double[] e = {x0, y0, z1}, f = {x1, y0, z1}, h = {x0, y1, z1}, k = {x1, y1, z1};
            side(g, image, c, d, a, light(tint, 0.82));
            side(g, image, k, h, f, light(tint, 0.82));
            side(g, image, h, c, e, light(tint, 0.62));
            side(g, image, d, k, b, light(tint, 0.62));
            side(g, image, h, k, c, tint);
        }

        private void cube(GuiGraphicsExtractor g, double x0, double y0, double z0, double x1, double y1, double z1, int color) {
            block(g, "white_concrete", x0, y0, z0, x1, y1, z1, color);
        }

        // flat animated water or lava far below
        private void sea(GuiGraphicsExtractor g, boolean lava, double level) {
            Identifier image = tex(lava ? "lava_still" : "water_still");
            long now = System.currentTimeMillis();
            int frames = lava ? 20 : 32, frame = (int) (now / (lava ? 220 : 110) % frames);
            for (int z = 45; z >= -18; z -= 3)
                for (int x = -36; x < 36; x += 3) {
                    double[] tl = project(x, level, z + 3), tr = project(x + 3, level, z + 3), bl = project(x, level, z);
                    if (tl[3] < 3 || bl[3] < 3) continue;
                    double glint = 0.86 + 0.14 * Math.sin(x * 0.7 + z * 1.3 + now / 600.0);
                    quad(g, image, tl, tr, bl, 0, frame * 16, 16, 16, 16, frames * 16,
                            light(lava ? 0xFFFFFFFF : 0xFF5B7CE8, glint));
                }
        }

        // little floating islands in the distance
        private void island(GuiGraphicsExtractor g, double x, double z, String top, String body) {
            for (int dx = -2; dx <= 2; dx++)
                for (int dz = -1; dz <= 1; dz++) {
                    int high = Math.max(0, 2 - Math.abs(dx) - Math.abs(dz) + (dx * 7 + dz * 3 & 1));
                    for (int y = 0; y <= high; y++) block(g, y == high ? top : body, x + dx, y - 3, z + dz, x + dx + 1, y - 2, z + dz + 1, 0xFFFFFFFF);
                }
        }

        private void dot(GuiGraphicsExtractor g, double x, double y, double z, double size, int color) {
            double[] p = project(x, y, z);
            int r = (int) Math.max(1, size * p[2] / 2);
            g.fill((int) p[0] - r, (int) p[1] - r, (int) p[0] + r, (int) p[1] + r, color);
        }

        // a point on a player: px,py,pz in skin pixels, limbs swing around their pivot height
        private double[] bone(double x, double y, double z, double px, double py, double pz, double pivot, double bend) {
            double dy = py - pivot, ry = pivot + dy * Math.cos(bend) - pz * Math.sin(bend), rz = dy * Math.sin(bend) + pz * Math.cos(bend);
            double lx = px / 16.0, lz = rz / 16.0;
            return project(x + lx * Math.cos(camA) + lz * Math.sin(camA), y + ry / 16.0, z - lx * Math.sin(camA) + lz * Math.cos(camA));
        }

        // one box of the skin: size w,h,d, its picture starts at (ox,oy)
        private void limb(GuiGraphicsExtractor g, Identifier skin, double x, double y, double z, double x0, double y0, double z0,
                int w, int h, int d, int ox, int oy, double pivot, double bend, double grow) {
            double ax = x0 - grow, bx1 = x0 + w + grow, ay = y0 - grow, by1 = y0 + h + grow, az = z0 - grow, bz = z0 + d + grow;
            double[] a = bone(x, y, z, ax, ay, az, pivot, bend), b = bone(x, y, z, bx1, ay, az, pivot, bend);
            double[] c = bone(x, y, z, ax, by1, az, pivot, bend), dd = bone(x, y, z, bx1, by1, az, pivot, bend);
            double[] e = bone(x, y, z, ax, ay, bz, pivot, bend), f = bone(x, y, z, bx1, ay, bz, pivot, bend);
            double[] hh = bone(x, y, z, ax, by1, bz, pivot, bend), k = bone(x, y, z, bx1, by1, bz, pivot, bend);
            quad(g, skin, c, dd, a, ox + d, oy + d, w, h, 64, 64, 0xFFFFFFFF);
            quad(g, skin, k, hh, f, ox + d + w + d, oy + d, w, h, 64, 64, 0xFFCCCCCC);
            quad(g, skin, hh, c, e, ox, oy + d, d, h, 64, 64, 0xFFB0B0B0);
            quad(g, skin, dd, k, b, ox + d + w, oy + d, d, h, 64, 64, 0xFFB0B0B0);
            quad(g, skin, hh, k, c, ox + d, oy, w, d, 64, 64, 0xFFFFFFFF);
        }

        // a player standing in the world, with a shadow and a name over their head
        private void actor(GuiGraphicsExtractor g, String name, double x, double y, double z, double swing, int tag) {
            var font = Minecraft.getInstance().font;
            if (y >= -0.1 && y < 3) {
                double[] s = project(x, 0.02, z);
                int rx = (int) (0.55 * s[2]), ry = Math.max(1, rx / 3);
                disc(g, (int) s[0], (int) s[1], ry, 0x55000000);
                g.fill((int) s[0] - rx, (int) s[1] - ry / 2, (int) s[0] + rx, (int) s[1] + ry / 2, 0x44000000);
            }
            Identifier skin = skinOf(name);
            if (skin != null) {
                double walk = Math.sin(swing) * (swing == 0 ? 0 : 0.8);
                // the side further from the camera goes first
                boolean leftFirst = project(x - 0.4 * Math.cos(camA), y, z + 0.4 * Math.sin(camA))[3]
                        > project(x + 0.4 * Math.cos(camA), y, z - 0.4 * Math.sin(camA))[3];
                limb(g, skin, x, y, z, -4, 0, -2, 4, 12, 4, 0, 16, 12, walk, 0);
                limb(g, skin, x, y, z, 0, 0, -2, 4, 12, 4, 16, 48, 12, -walk, 0);
                if (leftFirst) limb(g, skin, x, y, z, -8, 12, -2, 4, 12, 4, 40, 16, 22, -walk, 0);
                else limb(g, skin, x, y, z, 4, 12, -2, 4, 12, 4, 32, 48, 22, walk, 0);
                limb(g, skin, x, y, z, -4, 12, -2, 8, 12, 4, 16, 16, 12, 0, 0);
                if (leftFirst) limb(g, skin, x, y, z, 4, 12, -2, 4, 12, 4, 32, 48, 22, walk, 0);
                else limb(g, skin, x, y, z, -8, 12, -2, 4, 12, 4, 40, 16, 22, -walk, 0);
                limb(g, skin, x, y, z, -4, 24, -4, 8, 8, 8, 0, 0, 24, 0, 0);
                limb(g, skin, x, y, z, -4, 24, -4, 8, 8, 8, 32, 0, 24, 0, 0.5);
            } else {
                double[] p = project(x, y, z);
                avatar(g, name, (int) p[0], (int) p[1], (float) (p[2] / 16), swing);
            }
            double[] above = project(x, y + 2.35, z);
            float u = ui();
            int w = font.width(name);
            g.pose().pushMatrix();
            g.pose().translate((float) above[0], (float) (above[1] - 10 * u));
            g.pose().scale(u, u);
            g.fill(-w / 2 - 2, -2, w / 2 + 2, 10, 0x88000000);
            g.centeredText(font, name, 0, 0, tag);
            g.pose().popMatrix();
        }

        private void sky(GuiGraphicsExtractor g, int width, int height, int top, int bottom, int ground) {
            int horizon = (int) (midY - focus * pitchSin / pitchCos);
            g.fillGradient(0, 0, width, Math.max(0, horizon), top, bottom);
            g.fill(0, Math.max(0, horizon), width, height, ground);
            long now = System.currentTimeMillis();
            // shimmering streaks on the sea, lava or grass
            for (int k = 0; k < 90; k++) {
                int y = horizon + 3 + (k * k * 7) % Math.max(1, height - horizon - 4);
                int x = (int) ((k * 197 + now / (20 + k % 30)) % (width + 60)) - 30;
                g.fill(x, y, x + (int) (10 * ui()) + (y - horizon) / 8, y + Math.max(1, (int) (1.5f * ui())), 0x44FFFFFF);
            }
            for (int k = 0; k < 40; k++)
                g.fill((int) ((k * 131 + now / 60) % width), (int) ((k * 53 + now / 90) % Math.max(1, horizon)), (int) ((k * 131 + now / 60) % width) + 2,
                        (int) ((k * 53 + now / 90) % Math.max(1, horizon)) + 2, 0x88FFFFFF);
        }

        // ----- which kind of arena and knock-out each game uses
        private int mode() {
            return switch (type) {
                case LAVA -> 1; case LAST -> 2; case CHESTS -> 3; case BOMB -> 4; case BALLOON, HOLD -> 8;
                case HAZARD -> new int[]{1, 3, 4, 1, 3, 4, 1, 5, 6, 7}[style];
                default -> 0;
            };
        }

        private void gate(GuiGraphicsExtractor g, double x, double z) {
            block(g, "red_concrete", x - 2.1, -3, z - 0.3, x - 1.5, 4.5, z + 0.3, 0xFFFFFFFF);
            block(g, "red_concrete", x + 1.5, -3, z - 0.3, x + 2.1, 4.5, z + 0.3, 0xFFFFFFFF);
            block(g, "red_concrete", x - 2.4, 3.4, z - 0.2, x + 2.4, 3.9, z + 0.2, 0xFFFFFFFF);
            block(g, "black_concrete", x - 3, 4.5, z - 0.4, x + 3, 5.1, z + 0.4, 0xFFFFFFFF);
            block(g, "glowstone", x - 2.2, 5.1, z - 0.4, x - 1.4, 5.9, z + 0.4, 0xFFFFFFFF);
            block(g, "glowstone", x + 1.4, 5.1, z - 0.4, x + 2.2, 5.9, z + 0.4, 0xFFFFFFFF);
            dot(g, x - 1.8, 5.5, z, 2.2, 0x33FFD54F);
            dot(g, x + 1.8, 5.5, z, 2.2, 0x33FFD54F);
        }

        // ----- the drawn version of each game's build
        private static String picture(String block) {
            return switch (block) {
                case "grass_block" -> "grass_block_top"; case "hay_block" -> "hay_block_side"; case "tnt" -> "tnt_side";
                case "quartz_block" -> "quartz_block_side"; case "snow_block" -> "snow"; case "magma_block" -> "nether_bricks";
                case "purpur_pillar" -> "purpur_pillar"; case "cut_sandstone" -> "cut_sandstone"; default -> block;
            };
        }

        private final Map<String, Map<BlockPos, String>> drawnBuilds = new HashMap<>();

        // only faces with nothing next to them are drawn, furthest blocks first
        private void voxels(GuiGraphicsExtractor g, Map<BlockPos, String> blocks) {
            List<Map.Entry<BlockPos, String>> order = new ArrayList<>(blocks.entrySet());
            Map<BlockPos, Double> depth = new HashMap<>();
            for (var e : order) depth.put(e.getKey(), project(e.getKey().getX() + 0.5, e.getKey().getY() + 0.5, e.getKey().getZ() + 0.5)[3]);
            order.sort((a, b) -> Double.compare(depth.get(b.getKey()), depth.get(a.getKey())));
            for (var e : order) {
                BlockPos at = e.getKey();
                if (depth.get(at) < 3) continue;
                double x = at.getX(), y = at.getY(), z = at.getZ();
                Identifier image = tex(picture(e.getValue()));
                int tint = e.getValue().endsWith("leaves") ? 0xFF6BBF59 : e.getValue().equals("grass_block") ? 0xFF7CBD4B : 0xFFFFFFFF;
                if (!blocks.containsKey(at.offset(0, 0, -1)))
                    quad(g, image, project(x, y + 1, z), project(x + 1, y + 1, z), project(x, y, z), 0, 0, 16, 16, 16, 16, light(tint, 0.82));
                if (!blocks.containsKey(at.offset(-1, 0, 0)))
                    quad(g, image, project(x, y + 1, z + 1), project(x, y + 1, z), project(x, y, z + 1), 0, 0, 16, 16, 16, 16, light(tint, 0.62));
                if (!blocks.containsKey(at.offset(1, 0, 0)))
                    quad(g, image, project(x + 1, y + 1, z), project(x + 1, y + 1, z + 1), project(x + 1, y, z), 0, 0, 16, 16, 16, 16, light(tint, 0.62));
                if (!blocks.containsKey(at.offset(0, 1, 0)))
                    quad(g, image, project(x, y + 1, z + 1), project(x + 1, y + 1, z + 1), project(x, y + 1, z), 0, 0, 16, 16, 16, 16, tint);
            }
        }

        private void ground(GuiGraphicsExtractor g, Scenery look) {
            if (look.ground.equals("water") || look.ground.equals("lava")) {
                sea(g, look.ground.equals("lava"), -5);
                return;
            }
            Identifier image = tex(picture(look.ground));
            int tint = look.ground.equals("grass_block") ? 0xFF7CBD4B : 0xFFFFFFFF;
            for (int z = 45; z >= -18; z -= 3)
                for (int x = -36; x < 36; x += 3) {
                    double[] tl = project(x, -5, z + 3), tr = project(x + 3, -5, z + 3), bl = project(x, -5, z);
                    if (tl[3] > 3 && bl[3] > 3) quad(g, image, tl, tr, bl, 0, 0, 16, 16, 16, 16, tint);
                }
        }

        private void arena3d(GuiGraphicsExtractor g, int width, int height, double t) {
            int mode = mode(), n = lanes.size();
            boolean ice = type == Game.HAZARD && (style == 3 || style == 9);
            double radius = Math.min(12, Math.max(6, Math.sqrt(n) * 2.2)), clock = System.currentTimeMillis() / 1000.0;
            double spin = t < 0 ? t * 0.55 : Math.sin(t * 0.33) * 0.55;
            double zoom = t < 0 ? 1.5 + Math.min(1, -t / 3) : 1.5;
            camera(width, height, spin, radius * 0.95 * zoom / 1.5 + 2, radius * zoom + 4);
            Scenery look = Scenery.of(type, style);
            sky(g, width, height, look.skyTop, look.skyLow, shade(look.skyLow, 0.6));
            ground(g, look);
            // build once per scene; small previews skip the scenery to stay fast
            boolean small = width < 700;
            Map<BlockPos, String> blocks = drawnBuilds.computeIfAbsent(small ? "small" : "full", key -> {
                Map<BlockPos, String> made = new LinkedHashMap<>();
                if (!small) look.decorate(made, (int) radius + 4);
                made.putAll(look.platform(radius));
                return made;
            });
            voxels(g, blocks);
            List<int[]> homes = look.cells(radius);
            // where everybody is right now
            double[][] spot = new double[n][];
            Integer[] order = new Integer[n];
            for (int i = 0; i < n; i++) {
                int rank = ranked.indexOf(lanes.get(i));
                double live = Math.max(0, Math.min(t, rank == 0 ? 10 : outTime(rank)));
                int[] home = homes.get(Math.floorMod(i * 97, homes.size()));
                double x = home[0] + 0.5 + Math.sin(live * 2.1 + i) * 0.3, z = home[1] + 0.5 + Math.cos(live * 1.7 + i * 2) * 0.3;
                double y = mode == 8 ? 2.2 + Math.sin(clock * 2 + i) * 0.25 : 0;
                double gone = rank == 0 ? -1 : t - outTime(rank);
                if (gone > 0) {
                    double out = Math.atan2(x, z);
                    if (mode == 0) {
                        x += Math.sin(out) * gone * radius * 1.3;
                        z += Math.cos(out) * gone * radius * 1.3;
                        y = gone < 0.7 ? Math.sin(gone / 0.7 * Math.PI) * 2 : -(gone - 0.7) * 9;
                    } else if (mode == 1 || mode == 8) y -= gone * gone * 8;
                    else if (mode == 4) {
                        x += Math.sin(out) * gone * 7;
                        z += Math.cos(out) * gone * 7;
                        y = gone * 14 - gone * gone * 7;
                    } else if (mode == 5) y = gone * 7;
                    else if (mode == 6) {
                        x += Math.sin(gone * 12) * gone * 2;
                        z += Math.cos(gone * 12) * gone * 2;
                        y = gone * 6;
                    }
                }
                spot[i] = new double[]{x, y, z, gone, rank};
                order[i] = i;
            }
            Arrays.sort(order, Comparator.comparingDouble(i -> -project(spot[i][0], 0, spot[i][2])[3]));
            for (int i : order) {
                double x = spot[i][0], y = spot[i][1], z = spot[i][2], gone = spot[i][3];
                String name = lanes.get(i);
                boolean vanished = gone > 0 && (y < -3 || y > 12 || (mode == 2 || mode == 3) && gone > 0.15);
                if (mode == 8 && gone <= 0) {
                    double[] a = project(x, y + 2, z), b = project(x, y + 4, z);
                    g.fill((int) b[0], (int) b[1], (int) b[0] + 1, (int) a[1], 0xFFFFFFFF);
                    disc(g, (int) b[0], (int) b[1], (int) (b[2] * 0.7), COLORS[i % 8]);
                    disc(g, (int) (b[0] - b[2] * 0.25), (int) (b[1] - b[2] * 0.25), (int) (b[2] * 0.15), 0x99FFFFFF);
                }
                if (!vanished) actor(g, name, x, y, z, gone > 0 || t > 0 && t < 10 && mode != 8 ? t * 9 + i : 0, gone > 0 ? 0xFFFF7777 : 0xFFFFFFFF);
                if (type == Game.PVP && gone <= 0 && t > 0 && t < 10) {
                    double[] hand = project(x + 0.6, y + 1.1, z);
                    g.pose().pushMatrix();
                    g.pose().translate((float) hand[0], (float) hand[1]);
                    g.pose().rotate((float) (Math.sin(t * 8 + i) * 0.9));
                    g.pose().scale((float) (hand[2] / 14), (float) (hand[2] / 14));
                    g.item(new ItemStack(Items.DIAMOND_SWORD), -3, -13);
                    g.pose().popMatrix();
                }
                if (mode == 7 && gone > 0) cube(g, x - 0.7, 0, z - 0.7, x + 0.7, Math.min(2.3, gone * 12), z + 0.7, 0x9981D4FA);
                knockout(g, mode, spot[i], outTime(Math.max(1, (int) spot[i][4])), t);
            }
        }

        private void knockout(GuiGraphicsExtractor g, int mode, double[] spot, double when, double t) {
            if (spot[4] == 0) return;
            double x = spot[0], z = spot[2], before = when - t, after = t - when;
            if (mode == 2 && after > -0.1 && after < 0.35) {
                double px = x, pz = z;
                for (int k = 14; k > 0; k--) {
                    double nx = x + Math.sin(k * 7.1) * 0.6 * (k > 1 ? 1 : 0), nz = z + Math.cos(k * 5.3) * 0.6;
                    double[] a = project(px, k, pz), b = project(nx, k - 1, nz);
                    for (int s = 0; s < 8; s++) {
                        int bx0 = (int) (a[0] + (b[0] - a[0]) * s / 8), by0 = (int) (a[1] + (b[1] - a[1]) * s / 8);
                        int thick = (int) (3 * ui()) + 1;
                        g.fill(bx0 - thick, by0 - thick, bx0 + thick, by0 + thick, 0xFFFFF59D);
                    }
                    px = nx;
                    pz = nz;
                }
                g.fill(0, 0, viewW, viewH, 0x22FFFFFF);
            }
            if (mode == 3 && before > 0 && before < 0.8) {
                if (type == Game.HAZARD && style == 1) for (int k = 0; k < 4; k++)
                    dot(g, x + k * 0.5, before * 16 + k, z, 1.4 - k * 0.28, k == 0 ? 0xFF5D4037 : 0xBBFF7043);
                else cube(g, x - 0.8, before * 16 + 0.4, z - 0.5, x + 0.8, before * 16 + 1.4, z + 0.5, 0xFF455A64);
            }
            if (mode == 4 && before > 0 && before < 1.2) cube(g, x + 0.6, 0, z - 0.4, x + 1.4, 0.8, z + 0.4, (int) (t * 12) % 2 == 0 ? 0xFFD32F2F : 0xFFFFFFFF);
            if (mode == 5 && before < 1 && after < 1.3) {
                double[] top = project(x, 9, z), low = project(x, 0, z);
                polygon(g, new double[][]{{top[0] - 6, top[1]}, {top[0] + 6, top[1]}, {low[0] + low[2], low[1]}, {low[0] - low[2], low[1]}}, 0x5576FF03);
                cube(g, x - 1.4, 9, z - 1.4, x + 1.4, 9.5, z + 1.4, 0xFFB0BEC5);
                cube(g, x - 0.6, 9.5, z - 0.6, x + 0.6, 10.1, z + 0.6, 0xFF80CBC4);
            }
            if (mode == 6 && after > -0.5 && after < 1.2) for (int k = 0; k < 40; k++)
                dot(g, x + Math.sin(k * 0.8 + t * 14) * (0.3 + k * 0.05), k * 0.2, z + Math.cos(k * 0.8 + t * 14) * (0.3 + k * 0.05), 0.25, 0xAAECEFF1);
            if (after > 0 && after < 0.9 && mode != 5 && mode != 6 && mode != 7) {
                double from = mode == 0 && after < 0.7 ? 1 : 0.2;
                int color = mode == 1 ? 0xFFFF9100 : mode == 0 ? 0xFFE3F2FD : mode == 8 ? 0xFFFF4081 : 0xFFFFCA28;
                for (int k = 0; k < 28; k++) {
                    double a = k * 0.2244, speed = 1.5 + k % 4;
                    dot(g, x + Math.sin(a) * speed * after * 2, from + (3 + k % 5) * after - 7 * after * after, z + Math.cos(a) * speed * after * 2, 0.22, color);
                }
            }
        }

        private void race3d(GuiGraphicsExtractor g, int width, int height, double t) {
            int n = lanes.size();
            double x = Math.max(0, Math.min(10, t)), half = Math.max(4, n * 1.1);
            boolean water = type == Game.DUCK || type == Game.SPRINT && (style == 3 || style == 7);
            boolean rockets = type == Game.ROCKET;
            double[] at = new double[n];
            double leader = 0;
            for (int i = 0; i < n; i++) {
                double q = x / (10 + ranked.indexOf(lanes.get(i)) * 0.35);
                at[i] = q + 0.035 * Math.sin(x * 3 + i * 2) * (1 - q);
                leader = Math.max(leader, at[i]);
            }
            double follow = -16 + 32 * Math.min(0.9, leader * 0.85);
            double turn = t < 0 ? t * 0.3 : -0.28 + Math.sin(t * 0.4) * 0.1;
            camera(width, height, turn, rockets ? 5 : half * 0.8 + 3, rockets ? half * 2 + 8 : half * 1.2 + 10);
            double lift = rockets ? Math.max(0, leader * 26 - 5) : 0;
            Scenery look = Scenery.of(type, style);
            if (rockets) midY += focus * lift / (camD + 0.1) * 0.6;
            sky(g, width, height, look.skyTop, look.skyLow, shade(look.skyLow, 0.55));
            ground(g, look);
            if (width >= 700) voxels(g, drawnBuilds.computeIfAbsent("race", key -> {
                Map<BlockPos, String> made = new LinkedHashMap<>();
                look.decorate(made, (int) half + 5);
                return made;
            }));
            double shift = rockets ? 0 : follow;
            if (!rockets) {
                for (int i = 0; i < n; i++) {
                    double z0 = -half + i * 2 * half / n, z1 = -half + (i + 1) * 2 * half / n;
                    Identifier lane = tex(water ? "water_still" : picture(i % 2 == 0 ? look.floor : look.edge));
                    int tint = water ? i % 2 == 0 ? 0xFF4A6FE0 : 0xFF5B86F0 : 0xFFFFFFFF;
                    int frame = water ? (int) (System.currentTimeMillis() / 110 % 32) : 0;
                    for (int cell = -19; cell < 21; cell += 2) {
                        double[] tl = project(cell - shift, 0, z1), tr = project(cell + 2 - shift, 0, z1), bl = project(cell - shift, 0, z0);
                        if (tl[3] > 2 && bl[3] > 2) quad(g, lane, tl, tr, bl, 0, frame * 16, 16, 16, 16, water ? 512 : 16, tint);
                    }
                }
                for (int cell = 0; cell < 12; cell++)
                    for (int col = 0; col < 2; col++) {
                        double z0 = -half + cell * half / 6, z1 = z0 + half / 6, x0 = 16 + col * 0.6 - shift;
                        polygon(g, new double[][]{project(x0, 0.02, z0), project(x0 + 0.6, 0.02, z0), project(x0 + 0.6, 0.02, z1), project(x0, 0.02, z1)},
                                (cell + col) % 2 == 0 ? 0xFFFFFFFF : 0xFF212121);
                    }
                for (double post = -18; post <= 18; post += 4) {
                    block(g, "oak_planks", post - shift, 0, half + 0.6, post - shift + 0.4, 1.3, half + 1, 0xFFFFFFFF);
                    block(g, "oak_planks", post - shift, 0.8, half + 0.7, post - shift + 4, 1.05, half + 0.9, 0xFFFFFFFF);
                    block(g, "oak_leaves", post - shift + 1, 0, half + 2.5, post - shift + 2.5, 1.5, half + 4, 0xFF6BBF59);
                }
                cube(g, 16.3 - shift, 0, half + 0.2, 16.9 - shift, 6, half + 0.8, 0xFFC62828);
                cube(g, 16.3 - shift, 5.4, -half, 16.9 - shift, 6, half + 0.8, 0xFFFFD700);
            } else for (int i = 0; i < n; i++) cube(g, -half + i * 2 * half / n + 0.2, -lift - 0.6, -1, -half + (i + 1) * 2 * half / n - 0.2, -lift, 1, 0xFF616161);
            int[] mounts = {0xFFF48FB1, 0xFF66BB6A, 0xFFEF5350, 0xFF8D6E63, 0xFFD7CCC8, 0xFF43A047, 0xFFFFEB3B, 0xFF29B6F6, 0xFF90A4AE, 0xFFEEEEEE};
            // the far lanes are drawn first
            for (int i = n - 1; i >= 0; i--) {
                String name = lanes.get(i);
                double z = -half + (i + 0.5) * 2 * half / n;
                if (rockets) {
                    double rx = -half + (i + 0.5) * 2 * half / n, ry = at[i] * 26 - lift;
                    if (t > 0) for (int k = 0; k < 10; k++)
                        dot(g, rx + Math.sin(k * 9 + t * 30) * 0.2, ry - k * 0.35, 0, 0.55 - k * 0.045, k < 4 ? 0xFFFFEB3B : 0xAAFF5722);
                    cube(g, rx - 0.45, ry, -0.45, rx + 0.45, ry + 1.8, 0.45, 0xFFECEFF1);
                    cube(g, rx - 0.25, ry + 1.8, -0.25, rx + 0.25, ry + 2.5, 0.25, COLORS[i % 8]);
                    actor(g, name, rx, ry + 2.5, 0, 0, 0xFFFFFFFF);
                    continue;
                }
                double px = -16 + at[i] * 32 - shift, hop = t > 0 && t < 10 ? Math.abs(Math.sin(x * 9 + i)) * 0.35 : 0;
                int body = type == Game.DUCK ? 0xFFFFEB3B : type == Game.SPRINT ? mounts[style] : 0xFF8D5A34;
                if (t > 0 && t < 10) for (int k = 1; k < 5; k++)
                    dot(g, px - 1.2 - k * 0.55, 0.3 + Math.sin(k + x * 8) * 0.15, z, 0.55 - k * 0.09, water ? 0xAAE3F2FD : 0x99D7B899);
                if (!water) for (int leg = 0; leg < 2; leg++) cube(g, px - 0.8 + leg * 1.3, 0, z - 0.25, px - 0.5 + leg * 1.3, 0.6 + hop, z + 0.25, shade(body, 0.6));
                cube(g, px - 1, 0.5 + hop, z - 0.45, px + 0.9, 1.3 + hop, z + 0.45, body);
                cube(g, px + 0.7, 1.1 + hop, z - 0.3, px + 1.5, 1.9 + hop, z + 0.3, shade(body, 1.15));
                cube(g, px - 0.5, 1.3 + hop, z - 0.46, px + 0.3, 1.45 + hop, z + 0.46, COLORS[i % 8]);
                actor(g, name, px - 0.2, 1.3 + hop, z, 0, 0xFFFFFFFF);
            }
        }

        private void wheel3d(GuiGraphicsExtractor g, int width, int height, double t) {
            int n = lanes.size();
            double radius = Math.max(5, n * 0.55), p = Math.max(0, Math.min(1, t / 10));
            camera(width, height, 0, radius * 0.7 + 3, radius * 1.7 + 6);
            sky(g, width, height, 0xFF1A0933, 0xFF7B1FA2, 0xFF12061F);
            double landing = -2 * Math.PI * lanes.indexOf(ranked.get(0)) / n;
            double turn = landing - 2 * Math.PI * 5 * Math.pow(1 - p, 3);
            double[][] disc = new double[24][];
            for (int k = 0; k < 24; k++) disc[k] = project(Math.sin(k * Math.PI / 12) * (radius + 1), 0, Math.cos(k * Math.PI / 12) * (radius + 1));
            int reach = (int) radius + 1;
            for (int bz = reach; bz >= -reach; bz--)
                for (int bx0 = -reach; bx0 < reach; bx0++)
                    if (sq(bx0 + 0.5) + sq(bz + 0.5) <= sq(radius + 1))
                        quad(g, tex((bx0 + bz & 1) == 0 ? "quartz_block_side" : "purple_concrete"), project(bx0, 0, bz + 1), project(bx0 + 1, 0, bz + 1),
                                project(bx0, 0, bz), 0, 0, 16, 16, 16, 16, 0xFFFFFFFF);
            block(g, "gold_block", -1.2, 0, -radius - 1.2, 1.2, 0.5, -radius + 1.2, 0xFFFFFFFF);
            Integer[] order = new Integer[n];
            for (int i = 0; i < n; i++) order[i] = i;
            Arrays.sort(order, Comparator.comparingDouble(i -> Math.cos(2 * Math.PI * i / n + turn) * -1));
            for (int i : order) {
                double a = 2 * Math.PI * i / n + turn;
                boolean front = Math.cos(a) > Math.cos(Math.PI / n);
                actor(g, lanes.get(i), Math.sin(a) * radius, front ? 0.5 : 0, -Math.cos(a) * radius, 0, front ? 0xFFFFD700 : 0xFFFFFFFF);
            }
        }

        private String gameName() {
            return switch (type) {
                case WHEEL -> "SPIN WHEEL"; case LAST -> "LAST STANDING"; case BALLOON -> "BALLOON POP"; case HOLD -> "HANG ON";
                case RACE -> "HORSE DERBY"; case DUCK -> "DUCK RACE"; case ROCKET -> "ROCKET RACE"; case LAVA -> "FLOOR IS LAVA";
                case BOMB -> "BOMB PANIC"; case CHESTS -> "ANVIL DROP"; case PVP -> "GLADIATORS";
                case SPRINT -> SPRINTS[style].toUpperCase(Locale.ROOT); case HAZARD -> HAZARDS[style].toUpperCase(Locale.ROOT);
                default -> "MINIGAME";
            };
        }

        private void scene3d(GuiGraphicsExtractor g, int width, int height, double t) {
            var font = Minecraft.getInstance().font;
            if (type == Game.WHEEL) wheel3d(g, width, height, t);
            else if (type == Game.RACE || type == Game.DUCK || type == Game.ROCKET || type == Game.SPRINT) race3d(g, width, height, t);
            else arena3d(g, width, height, t);
            // title card while the camera flies in
            if (t < 0.6) {
                float scale = Math.max(2, width / 170f);
                int slide = t < -2.6 ? (int) ((-2.6 - t) * 1600) : 0;
                g.pose().pushMatrix();
                g.pose().translate(width / 22f - slide, height * 0.66f);
                g.pose().scale(scale, scale);
                g.text(font, gameName(), 1, 1, 0xFF000000, false);
                g.text(font, gameName(), 0, 0, 0xFFFFFFFF, false);
                g.pose().popMatrix();
                int under = (int) (height * 0.66f + scale * 10) + 4;
                g.fill(width / 22 - slide, under, width / 22 - slide + (int) (font.width(gameName()) * scale), under + (int) (3 * ui()), 0xFF40C4FF);
                g.pose().pushMatrix();
                g.pose().translate(width / 22f - slide, under + 9 * ui());
                g.pose().scale(2 * ui(), 2 * ui());
                g.text(font, lanes.size() + " players  -  playing for " + prize, 0, 0, 0xFFFFD54F, true);
                g.pose().popMatrix();
                if (t < 0) {
                    g.pose().pushMatrix();
                    g.pose().translate(width / 2f, height * 0.16f);
                    g.pose().scale(7 * ui(), 7 * ui());
                    g.centeredText(font, "" + (int) Math.ceil(-t), 0, 0, accent());
                    g.pose().popMatrix();
                }
            }
        }

        void scene(GuiGraphicsExtractor g, int width, int height, double t) {
            if (threeD) scene3d(g, width, height, t);
            else scene2d(g, width, height, t);
        }

        private void scene2d(GuiGraphicsExtractor g, int width, int height, double t) {
            var font = Minecraft.getInstance().font;
            double x = Math.max(0, Math.min(10, t));
            int n = lanes.size();
            int sky = switch (type) {
                case RACE -> 0xFF2E7D32; case DUCK -> 0xFF1565C0; case ROCKET -> 0xFF0B0B2A;
                case LAVA -> 0xFF3B1F1F; case WHEEL -> 0xFF3A1C5E; case LAST -> 0xFF3B4658; case SPRINT -> 0xFF81D4FA; case HAZARD -> 0xFF37476A; case PVP -> 0xFF6D4C41; case CHESTS -> 0xFF4E342E; default -> 0xFF87CEEB; };
            g.fillGradient(0, 0, width, height, sky, (sky & 0xFFFEFEFE) >>> 1 | 0xFF000000);
            if (type == Game.ROCKET) for (int i = 0; i < 90; i++) g.fill((i * 137) % width, (i * 71) % height, (i * 137) % width + 2, (i * 71) % height + 2, 0x99FFFFFF);
            if (type == Game.BALLOON || type == Game.HOLD) for (int i = 0; i < 6; i++) {
                int cl = (int) ((i * 211 + System.currentTimeMillis() / 60) % (width + 140)) - 120, top = 60 + (i * 53) % 130;
                rounded(g, cl, top, 100, 22, 0x66FFFFFF);
                rounded(g, cl + 22, top - 12, 52, 30, 0x66FFFFFF);
            }
            if (type == Game.RACE || type == Game.DUCK) for (int i = 0; i <= n; i++) {
                int lane = 34 + i * (height - 68) / n - 18;
                for (int dash = 0; dash < width; dash += 34) g.fill(dash, lane, dash + 18, lane + 2, 0x55FFFFFF);
            }
            backdrop(g, width, height);
            if (type == Game.RACE || type == Game.DUCK) track(g, width, height, t);
            if (type == Game.SPRINT) sprint(g, width, height, t);
            if (type == Game.HAZARD) hazard(g, width, height, t);
            // a grandstand full of people behind the arena games
            if (type == Game.PVP) {
                for (int row = 0; row < 5; row++) {
                    g.fill(0, 40 + row * 16, width, 54 + row * 16, row % 2 == 0 ? 0xFF2B2B3D : 0xFF343449);
                    for (int seat = 6; seat < width; seat += 15) {
                        int bounce = (int) ((System.currentTimeMillis() / 180 + seat / 7 + row) % 5) == 0 ? 2 : 0;
                        disc(g, seat + row % 2 * 7, 47 + row * 16 - bounce, 4, COLORS[(seat / 15 + row * 3) % 8]);
                    }
                }
            }
            if (type == Game.ROCKET) {
                g.fill(0, height - 44, width, height, 0xFF4A4A55);
                for (int pad = 0; pad < n; pad++) {
                    int cx = (pad * 2 + 1) * width / (n * 2);
                    g.fill(cx - 22, height - 46, cx + 22, height - 40, 0xFFFFC107);
                    g.fill(cx - 24, height - 100, cx - 21, height - 46, 0xFFB0BEC5);
                }
            }
            for (int i = 0; type != Game.WHEEL && type != Game.PVP && type != Game.RACE && type != Game.DUCK && type != Game.SPRINT && type != Game.HAZARD && i < n; i++) {
                int rank = ranked.indexOf(lanes.get(i)), color = COLORS[i % 8];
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
                    int cx = (i * 2 + 1) * width / (n * 2);
                    int y = height - 60 - (int) (x / (10 + rank * 0.35) * (height - 110));
                    if (t > 0 && t < 10) for (int f = 0; f < 4; f++)
                        disc(g, cx, y + 16 + f * 6 + (int) (x * 40) % 3, 6 - f, f < 2 ? 0xFFFFEB3B : 0xAAFF5722);
                    sprite(g, ROCKET, cx - 9, y - 10, 2, color, false);
                    head(g, name, cx - 5, y - 4, 10);
                } else if (type == Game.DUCK || type == Game.RACE) {
                    int y = 34 + i * (height - 68) / n;
                    double q = x / (10 + rank * 0.35);
                    double pos = q + 0.04 * Math.sin(x * 3 + i * 2) * (1 - q);
                    int hx = 10 + (int) (Math.max(0, pos) * (width - 70));
                    boolean step = t > 0 && t < 10 && ((int) (x * 9) + i) % 2 == 0;
                    g.fill(width - 32, y - 4, width - 29, y + 18, 0xFFFFFFFF);
                    if (type == Game.RACE) sprite(g, step ? HORSE_B : HORSE_A, hx, y - 4 - (step ? 2 : 0), 2, color, false);
                    else sprite(g, DUCK_ART, hx, y + (step ? -1 : 2), 2, color, false);
                    head(g, name, hx + (type == Game.RACE ? 9 : 5), y - (type == Game.RACE ? 9 : 5), 11);
                    rounded(g, hx - 6 - font.width(name), y + 2, font.width(name) + 5, 12, 0xAA000000);
                    g.text(font, name, hx - 4 - font.width(name), y + 4, 0xFFFFFFFF, true);
                } else {
                    int cx = (i * 2 + 1) * width / (n * 2);
                    double out = rank == 0 ? 99 : 10 - (rank - 1) * 8.0 / Math.max(1, n - 1);
                    boolean gone = t >= out;
                    int r = type == Game.BALLOON ? 16 + (int) (x * 2.4) : 13;
                    int cy = height / 2 - 20 + (int) (Math.sin(x * 2 + i) * 5);
                    int feet = height / 2 + 45;
                    if (type == Game.LAVA) {
                        int py = height / 2 + (gone ? (int) Math.min(40, (t - out) * 90) : 0);
                        avatar(g, name, cx, py + 6, 1.4f, 0);
                        if (!gone) g.fill(cx - 12, height / 2 + 7, cx + 12, height / 2 + 14, 0xFF9E9E9E);
                        g.fill(cx - width / (n * 2), height / 2 + 36, cx + width / (n * 2) + 1, height / 2 + 50, 0xFFFF5722);
                    } else if (type == Game.BOMB) {
                        if (gone) g.centeredText(font, "BOOM!", cx, height / 2, 0xFFFF0000);
                        else {
                            avatar(g, name, cx, height / 2 + 28, 1.4f, x * 11 + i);
                        }
                    } else if (type == Game.CHESTS) {
                        int py = height / 2;
                        boolean gold = rank == 0 && t >= 10;
                        if (gold) for (int ray = 0; ray < 12; ray++)
                            disc(g, cx + (int) (Math.cos(ray * 0.524 + x) * 26), py + (int) (Math.sin(ray * 0.524 + x) * 20), 3, 0xCCFFEE55);
                        sprite(g, gone || gold ? CHEST_OPEN_ART : CHEST_SHUT, cx - 21, py - 6, 3, color, gold);
                        if (gone) g.centeredText(font, "empty", cx, py - 16, 0xFFBBBBBB);
                        else if (gold) g.centeredText(font, "GOLD!", cx, py - 20, 0xFFFFD700);
                    } else if (type == Game.LAST) {
                        int py = height / 2;
                        if (gone) g.fill(cx - 12, py + 8, cx + 12, py + 12, 0xFF222222);
                        else {
                            avatar(g, name, cx, py + 12, 1.4f, 0);
                        }
                        g.fill(cx - 14, py + 12, cx + 14, py + 18, 0xFF777777);
                    } else if (type == Game.HOLD) {
                        feet += gone ? (int) ((t - out) * (t - out) * 250) : (int) (Math.sin(x * 2 + i) * 5);
                        avatar(g, name, cx, feet, 1.4f, 0);
                    }
                    if (type == Game.BALLOON && !gone || type == Game.HOLD) {
                        for (int dy = -r; dy <= r; dy++) {
                            int w = (int) Math.sqrt(r * r - dy * dy);
                            g.fill(cx - w, cy + dy, cx + w, cy + dy + 1, color);
                        }
                        g.fill(cx, cy + r, cx + 1, cy + r + 18, 0xFFFFFFFF);
                    } else if (type == Game.BALLOON) g.centeredText(font, "POP!", cx, cy, 0xFFFF0000);
                    if (!gone && type != Game.BOMB && type != Game.CHESTS && type != Game.LAVA && type != Game.LAST)
                        g.fill(cx - r / 2, cy - r / 2, cx - r / 4, cy - r / 4, 0x99FFFFFF);
                    if (type == Game.BALLOON && !gone) head(g, name, cx - r * 2 / 3, cy - r * 2 / 3, r * 4 / 3);
                    if (type == Game.CHESTS) head(g, name, cx - 8, height / 2 + 24, 16);
                }
                g.pose().popMatrix();
                // name tag, drawn without the enlargement so it stays on screen
                int tagX = (i * 2 + 1) * width / (n * 2), tagY = type == Game.ROCKET ? height - 40 - (i % 2) * 13 : height / 2 + 108 + (i % 2) * 14;
                boolean out = elimination() && ranked.indexOf(name) > 0 && t >= outTime(ranked.indexOf(name));
                rounded(g, tagX - font.width(name) / 2 - 3, tagY - 2, font.width(name) + 6, 12, 0xBB000000);
                g.centeredText(font, name, tagX, tagY, out ? 0xFF888888 : 0xFFFFFFFF);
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
            effects(g, width, height, t);
            // cinema bars slide in
            int bar = bars ? (int) Math.min(30, (t + 3) * 40) : 0;
            g.fill(0, 0, width, bar, 0xFF000000);
            g.fill(0, height - bar, width, height, 0xFF000000);
            String heading = switch (type) {
                case BALLOON -> "LAST TO POP"; case HOLD -> "HOLD THE BALLOON"; case RACE -> "HORSE RACE";
                case DUCK -> "DUCK RACE"; case ROCKET -> "ROCKET RACE"; case LAVA -> "FLOOR IS LAVA";
                case BOMB -> "BOMB PASS"; case WHEEL -> "SPIN WHEEL"; case LAST -> "LAST STANDING"; case PVP -> "PVP BATTLE"; case SPRINT -> SPRINTS[style].toUpperCase(Locale.ROOT); case HAZARD -> HAZARDS[style].toUpperCase(Locale.ROOT); default -> "TREASURE CHESTS"; };
            rounded(g, width / 2 - 150, 4, 300, 22, 0xDD12121C);
            g.fill(width / 2 - 140, 23, width / 2 + 140, 25, accent());
            g.centeredText(font, heading + " - " + prize, width / 2, 10, accent());
            if (t < 0) {
                g.pose().pushMatrix();
                g.pose().translate(width / 2f, height / 2f - 110);
                g.pose().scale(6, 6);
                g.centeredText(font, "" + (int) Math.ceil(-t), 0, 0, accent());
                g.pose().popMatrix();
            }
            if (t >= 10.5) {
                for (int i = 0; confetti && i < 80; i++) {
                    int px = (i * 97) % width, py = (int) ((t * (40 + i % 30) + i * 37) % height);
                    g.fill(px, py, px + 3, py + 3, COLORS[i % 8]);
                }
            }
            if (t >= 0 && t < 10) g.fill(20, height - 14, 20 + (int) ((width - 40) * (1 - t / 10)), height - 8, accent());
        }

        private static void disc(GuiGraphicsExtractor g, int cx, int cy, int r, int color) {
            for (int dy = -r; dy <= r; dy += 2) {
                int w = (int) Math.sqrt(r * r - dy * dy);
                g.fill(cx - w, cy + dy, cx + w, cy + dy + 2, color);
            }
        }

        private static void bird(GuiGraphicsExtractor g, int x, int y, int dir, double phase, int color) {
            int flap = (int) (Math.sin(phase) * 9);
            disc(g, x, y, 8, color);
            disc(g, x + dir * 9, y - 4, 5, color);
            g.fill(x + dir * 13 - 3, y - 4, x + dir * 13 + 4, y - 1, 0xFFFF9800);
            g.fill(x + dir * 10, y - 6, x + dir * 10 + 2, y - 4, 0xFF000000);
            g.fill(x - 7, Math.min(y, y - flap) - 1, x + 3, Math.max(y, y - flap) + 1, 0xDD333333);
        }

        private static void bolt(GuiGraphicsExtractor g, int x, int bottom) {
            for (int y = 0; y < bottom; y += 14) {
                int bend = (y / 14) % 2 == 0 ? 7 : -7;
                g.fill(x + bend - 3, y, x + bend + 3, y + 15, 0xFFFFFF66);
                g.fill(x + bend - 1, y, x + bend + 1, y + 15, 0xFFFFFFFF);
            }
        }

        static final String[] HORSE_A = {"..........mmbb..", ".........mbbbkb.", "........mbbbbbbb", "........mbbb.bbb",
                "mm.....cccbbb...", "mmbbbbbcccbbb...", "m.bbbbbbbbbbb...", "..bbbbbbbbbbb...", "..bb.bb...bb.bb.", ".bb...bb..bb..bb", ".dd....dd.dd..dd"};
        static final String[] HORSE_B = {"..........mmbb..", ".........mbbbkb.", "........mbbbbbbb", "........mbbb.bbb",
                "mm.....cccbbb...", "mmbbbbbcccbbb...", "m.bbbbbbbbbbb...", "..bbbbbbbbbbb...", "...bbbb...bbbb..", "....bbb....bbb..", "....dd......dd.."};
        static final String[] DUCK_ART = {"......yyyy...", ".....yyykyy..", ".....yyyyyooo", "......yyyy...",
                "y...yyyyyy...", "yyyyyccyyyy..", ".yyyycccyyy..", "..yyyyyyyy..."};
        static final String[] CHEST_SHUT = {".dddddddddddd.", "dbbbbbbbbbbbbd", "dbbbbbbbbbbbbd", "dccccccccccccd",
                "ddddddggdddddd", "dbbbbbggbbbbbd", "dbbbbbbbbbbbbd", "dddddddddddddd"};
        static final String[] CHEST_OPEN_ART = {".dccccccccccd.", ".dbbbbbbbbbbd.", "..dddddddddd..", "dkkkkkkkkkkkkd",
                "dddddddddddddd", "dbbbbbggbbbbbd", "dbbbbbbbbbbbbd", "dddddddddddddd"};
        static final String[] ROCKET = {"....w....", "...www...", "..wwwww..", "..wkkkw..", "..wkkkw..", "..wwwww..",
                "..wcccw..", "..wwwww..", ".cwwwwwc.", "ccwwwwwcc", "cc.ddd.cc"};

        private static String[] mirrored(String[] art) {
            int width = 0;
            for (String row : art) width = Math.max(width, row.length());
            String[] flipped = new String[art.length];
            for (int i = 0; i < art.length; i++)
                flipped[i] = new StringBuilder(art[i] + ".".repeat(width - art[i].length())).reverse().toString();
            return flipped;
        }

        private static void sprite(GuiGraphicsExtractor g, String[] art, int x, int y, int size, int own, boolean gold) {
            for (int row = 0; row < art.length; row++)
                for (int col = 0; col < art[row].length(); col++) {
                    int color = switch (art[row].charAt(col)) {
                        case 'b' -> 0xFF9C6B3C; case 'd' -> 0xFF3E2A18; case 'm' -> 0xFF5D4030;
                        case 'c' -> own; case 'w' -> 0xFFECEFF1; case 'k' -> gold ? 0xFFFFD700 : 0xFF101010;
                        case 'y' -> 0xFFFFE135; case 'o' -> 0xFFFF9800; case 'g' -> 0xFFFFD700;
                        default -> 0;
                    };
                    if (color != 0) g.fill(x + col * size, y + row * size, x + (col + 1) * size, y + (row + 1) * size, color);
                }
        }

        private static void oval(GuiGraphicsExtractor g, int cx, int cy, int rx, int ry, int color) {
            for (int dy = -ry; dy < ry; dy += 2) {
                int w = (int) (rx * Math.sqrt(1 - (double) dy * dy / ((double) ry * ry)));
                g.fill(cx - w, cy + dy, cx + w, cy + dy + 2, color);
            }
        }

        private static void rail(GuiGraphicsExtractor g, int cx, int cy, int rx, int ry) {
            for (int k = 0; k < 360; k++) {
                int x = cx + (int) (Math.cos(k * Math.PI / 180) * rx), y = cy + (int) (Math.sin(k * Math.PI / 180) * ry);
                g.fill(x, y, x + 3, y + 3, 0xFFF5F5F5);
                if (k % 8 == 0) g.fill(x, y, x + 3, y + 9, 0xFFBDBDBD);
            }
        }

        // pig, turtle, car, boat, snail, frog, bee, fish, minecart, sheep
        private static final String[][] RUNNERS = {
                {"..........aa..", ".aaaaaaaaaakaa", "aaaccccaaaaaoo", "aaaccccaaaaaoo", ".aaaaaaaaaaaa.", "..dd.....dd..."},
                {"....dddd......", "...dccccd..aa.", "..dccccccd.aka", ".dddddddddaaaa", "..aa....aa....", ".............."},
                {"....cccccc....", "...cwwcwwc....", "cccccccccccccy", "cccccccccccccc", "..kk......kk..", "..kk......kk.."},
                {".....cccc.....", "......c.......", "dwwwwwwwwwwwd.", ".dddddddddddd.", "..dddddddddd..", "..............."},
                {"....ccc....k.k", "...cdddc...a.a", "..cdcccdc..aaa", "..cdcdcdc..aaa", "...cdddc.aaaaa", "aaaaaaaaaaaaa."},
                {".......kk..kk.", "......aaaaaaaa", "..aaaaccaaaooo", ".aaaaaccaaaaa.", "aaa..aaaa..aa.", "aa...........a"},
                {"....ww..ww....", "...wwww.wwww..", "..yyddyyddyyk.", ".yyyddyyddyyyy", "..yyddyyddyy..", "...d..c...d..."},
                {"c.....aaaa....", "cc..aaaaaaaa..", "cccaaaaaaaaka.", "cccaaaaaaaaaaa", "cc..aaaaaaaa..", "c.....aaaa...."},
                {"...cc.........", "..cccc........", "ddddddddddddd.", "dwwwwwwwwwwwd.", ".ddddddddddd..", "..kk.....kk..."},
                {"..wwwwwwww....", ".wwwwwwwwwwdd.", "wwwccccwwwwdkd", "wwwccccwwwwddd", ".wwwwwwwwww...", "..dd....dd...."}};
        private static final int[] RUNNER_COLORS = {0xFFF48FB1, 0xFF66BB6A, 0xFFEF5350, 0xFF8D6E63, 0xFFD7CCC8,
                0xFF43A047, 0xFFFFEB3B, 0xFF29B6F6, 0xFF90A4AE, 0xFFEEEEEE};

        private void sprint(GuiGraphicsExtractor g, int width, int height, double t) {
            var font = Minecraft.getInstance().font;
            int n = lanes.size();
            double x = Math.max(0, Math.min(10, t)), clock = System.currentTimeMillis() / 1000.0;
            boolean water = style == 3 || style == 7;
            int ground = water ? 0xFF1E88E5 : style == 2 ? 0xFF424242 : style == 8 ? 0xFF5D4037 : 0xFF7CB342;
            for (int k = 0; k < 7; k++) mountain(g, k * width / 6, 96, 90, 46 + k % 3 * 14, 0xFF558B7A);
            g.fill(0, 96, width, height, ground);
            for (int i = 0; i < n; i++) {
                int top = 100 + i * (height - 130) / n, size = (height - 130) / n;
                g.fill(0, top, width, top + 2, 0x66FFFFFF);
                if (water) for (int wx = 0; wx < width; wx += 46)
                    g.fill(wx + (int) (clock * 30 % 46), top + size / 2 + 6, wx + 20 + (int) (clock * 30 % 46), top + size / 2 + 8, 0x66FFFFFF);
                if (style == 8) for (int wx = 0; wx < width; wx += 18) g.fill(wx, top + size - 10, wx + 8, top + size - 6, 0xFFBDBDBD);
                double q = x / (10 + ranked.indexOf(lanes.get(i)) * 0.35);
                double pos = q + 0.04 * Math.sin(x * 3 + i * 2) * (1 - q);
                int hx = 12 + (int) (Math.max(0, pos) * (width - 90));
                boolean moving = t > 0 && t < 10;
                int hop = !moving ? 0 : style == 5 ? (int) (Math.abs(Math.sin(x * 7 + i)) * 14) : (int) (Math.abs(Math.sin(x * 12 + i)) * 3);
                String[] art = RUNNERS[style];
                for (int row = 0; row < art.length; row++)
                    for (int col = 0; col < art[row].length(); col++) {
                        int color = switch (art[row].charAt(col)) {
                            case 'a' -> RUNNER_COLORS[style]; case 'c' -> COLORS[i % 8]; case 'd' -> 0xFF5D4037;
                            case 'k' -> 0xFF111111; case 'w' -> 0xFFF5F5F5; case 'y' -> 0xFFFFEB3B; case 'o' -> 0xFFE91E63;
                            default -> 0;
                        };
                        if (color != 0) g.fill(hx + col * 3, top + size - 24 - hop + row * 3, hx + col * 3 + 3, top + size - 21 - hop + row * 3, color);
                    }
                head(g, lanes.get(i), hx + 12, top + size - 40 - hop, 18);
                g.text(font, lanes.get(i), hx + 46, top + size - 18, 0xFFFFFFFF, true);
            }
            for (int step = 100; step < height - 30; step += 8)
                g.fill(width - 30 + (step / 8 % 2) * 6, step, width - 24 + (step / 8 % 2) * 6, step + 8, 0xFFFFFFFF);
        }

        private void hazard(GuiGraphicsExtractor g, int width, int height, double t) {
            var font = Minecraft.getInstance().font;
            int n = lanes.size(), floor = height / 2 + 50;
            long now = System.currentTimeMillis();
            int ground = switch (style) {
                case 0 -> 0xFF1565C0; case 3, 9 -> 0xFFB3E5FC; case 7 -> 0xFF33691E; default -> 0xFF6D4C41;
            };
            for (int k = 0; k < 6; k++) mountain(g, k * width / 5, floor, 130, 100 + k % 3 * 40, 0xFF2A3350);
            g.fill(0, floor, width, height, ground);
            for (int i = 0; i < n; i++) {
                int rank = ranked.indexOf(lanes.get(i)), cx = (i * 2 + 1) * width / (n * 2);
                double out = rank == 0 ? 99 : outTime(rank), after = t - out, before = out - t;
                int drawX = cx, feet = floor - 8;
                boolean standing = after < 0, visible = true;
                if (!standing) switch (style) {
                    case 0, 3, 6 -> feet += (int) (after * 120);
                    case 7 -> feet -= (int) (after * 150);
                    case 8 -> { drawX += (int) (Math.sin(after * 14) * after * 60); feet -= (int) (after * 110); }
                    case 9 -> { }
                    default -> visible = false;
                }
                if (style == 6) g.fill(cx - 22, floor - 8, standing ? cx + 22 : cx - 16, floor, 0xFFBCAAA4);
                else if (style != 0) g.fill(cx - 22, floor - 8, cx + 22, floor, style == 3 ? 0xFFE1F5FE : 0xFF9E9E9E);
                else g.fill(cx - 20, floor - 8, cx + 20, floor + 2, 0xFF8D6E63);
                if (visible && feet < height + 60 && feet > -60) avatar(g, lanes.get(i), drawX, feet, 1.6f, 0);
                if (style == 2 && standing && before < 1.5) {
                    g.fill(cx + 12, floor - 28, cx + 32, floor - 8, (now / 100 % 2) == 0 ? 0xFFD32F2F : 0xFFFFFFFF);
                    g.centeredText(font, "TNT", cx + 22, floor - 22, 0xFF000000);
                }
                if (style == 0 && before < 0.9 && after < 0.7) {
                    int up = floor + 30 - (int) (Math.max(0, 0.9 - Math.abs(after)) * 60);
                    mountain(g, cx + 26, up, 14, 30, 0xFF78909C);
                    for (int k = -3; k <= 3; k++) g.fill(cx + k * 6, up - 4, cx + k * 6 + 3, up + 3, 0xFFFFFFFF);
                }
                if (style == 1 && before < 0.8 && before > 0) {
                    int my = floor - 40 - (int) (before * 320);
                    for (int k = 4; k >= 0; k--) disc(g, cx + k * 7, my - k * 12, 18 - k * 3, k == 0 ? 0xFF6D4C41 : 0xAAFF7043);
                }
                if (style == 4 && before < 0.8) {
                    int ay = floor - 20 - (int) (Math.max(0, before) * 330);
                    g.fill(cx - 22, ay, cx + 22, ay + 10, 0xFF37474F);
                    g.fill(cx - 10, ay + 10, cx + 10, ay + 20, 0xFF455A64);
                }
                if (style == 5 && before < 1.6 && before > 0) {
                    int creeper = cx + 24 + (int) (before * 60);
                    g.fill(creeper - 10, floor - 46, creeper + 10, floor - 8, now / 120 % 2 == 0 ? 0xFF4CAF50 : 0xFFE8F5E9);
                    g.fill(creeper - 7, floor - 42, creeper - 3, floor - 38, 0xFF000000);
                    g.fill(creeper + 3, floor - 42, creeper + 7, floor - 38, 0xFF000000);
                    g.fill(creeper - 3, floor - 36, creeper + 3, floor - 28, 0xFF000000);
                }
                if (style == 7 && before < 1 && after < 1.2) {
                    g.fill(cx - 16, 110, cx + 16, floor - 8, 0x5576FF03);
                    disc(g, cx, 104, 18, 0xFF80CBC4);
                    g.fill(cx - 34, 108, cx + 34, 118, 0xFFB0BEC5);
                }
                if (style == 9) {
                    if (standing && before < 0.6) g.fill(cx - 3, 40, cx + 3, floor - 40, 0xCC81D4FA);
                    if (!standing) rounded(g, cx - 20, floor - 66, 40, 60, 0x9981D4FA);
                }
                if ((style == 2 || style == 5 || style == 1) && after > 0 && after < 0.5) disc(g, cx, floor - 24, (int) (after * 120), 0xBBFF8F00);
                if (style == 8 && !standing) for (int k = 0; k < 8; k++)
                    g.fill(drawX - 24 + k * 2, feet - k * 8, drawX + 24 - k * 2, feet - k * 8 + 3, 0x66ECEFF1);
                g.centeredText(font, lanes.get(i), cx, floor + 10 + (i % 2) * 11, standing ? 0xFFFFFFFF : 0xFF777777);
            }
            if (style == 0) for (int wx = 0; wx < width; wx += 30)
                g.fill(wx, floor + 6 + (int) (Math.sin(now / 250.0 + wx) * 3), wx + 18, floor + 9 + (int) (Math.sin(now / 250.0 + wx) * 3), 0xAAFFFFFF);
        }

        private static void person(GuiGraphicsExtractor g, int cx, int feet, int color, double swing) {
            int step = (int) (Math.sin(swing) * 3);
            g.fill(cx - 6 - step, feet - 12, cx - 1 - step, feet, 0xFF283593);
            g.fill(cx + 1 + step, feet - 12, cx + 6 + step, feet, 0xFF283593);
            g.fill(cx - 7, feet - 28, cx + 7, feet - 12, color);
            g.fill(cx - 12, feet - 28 + step, cx - 7, feet - 15 + step, 0xFFC68642);
            g.fill(cx + 7, feet - 28 - step, cx + 12, feet - 15 - step, 0xFFC68642);
            g.fill(cx - 6, feet - 40, cx + 6, feet - 28, 0xFFFFCC99);
        }

        private static void mountain(GuiGraphicsExtractor g, int cx, int base, int half, int high, int color) {
            for (int y = 0; y < high; y += 2) {
                int w = half * y / high;
                g.fill(cx - w, base - high + y, cx + w, base - high + y + 2, color);
            }
        }

        private void backdrop(GuiGraphicsExtractor g, int width, int height) {
            long now = System.currentTimeMillis();
            int ground = height - 64;
            if (type == Game.BALLOON || type == Game.HOLD) {
                for (int k = 0; k < 3; k++)
                    bird(g, (int) ((now / 1000.0 * (60 + k * 25) + k * 300) % (width + 80)) - 40, 50 + k * 34, 1, now / 1000.0 * 12 + k, 0xFF555577);
                disc(g, width - 80, 75, 46, 0x33FFF59D);
                disc(g, width - 80, 75, 30, 0xFFFFEE58);
                for (int k = 0; k < 6; k++) {
                    mountain(g, k * width / 5, ground, 150, 130 + k % 3 * 35, 0xFF6D8B9C);
                    mountain(g, k * width / 5, ground - 96 - k % 3 * 35 + 34, 39, 34, 0xFFF5F9FA);
                }
                g.fillGradient(0, ground, width, height, 0xFF66BB6A, 0xFF2E7D32);
                for (int x = 25; x < width; x += 83) {
                    g.fill(x - 3, ground - 6, x + 3, ground + 18, 0xFF5D4037);
                    disc(g, x, ground - 16, 17, 0xFF2E7D32);
                    disc(g, x - 8, ground - 8, 11, 0xFF388E3C);
                    g.fill(x + 30, ground + 4, x + 56, ground + 24, 0xFFD7CCC8);
                    mountain(g, x + 43, ground + 4, 17, 14, 0xFFC62828);
                }
            } else if (type == Game.LAVA) {
                mountain(g, width / 2, height - 20, width / 2, height - 130, 0xFF2A1A1A);
                mountain(g, width / 2, height - 20, width / 3, height - 160, 0xFF3A2222);
                for (int k = 0; k < 26; k++) {
                    double rise = (now / 2600.0 + k * 0.173) % 1;
                    disc(g, width / 2 + (int) (Math.sin(k * 2.4) * rise * 140), 120 - (int) (rise * 90), 6 + (int) (rise * 14), 0x55777777);
                }
                disc(g, width / 2, 126, 22, 0xFFFF6D00);
            } else if (type == Game.CHESTS) {
                for (int y = 0; y < height; y += 32)
                    for (int x = -(y / 32 % 2) * 24; x < width; x += 48)
                        g.fill(x + 1, y + 1, x + 47, y + 31, (x + y) % 5 == 0 ? 0xFF4A4A4A : 0xFF3A3A3D);
                for (int x = 70; x < width; x += 170) {
                    int flicker = (int) (now / 90 + x) % 3;
                    disc(g, x, 130, 40 + flicker * 3, 0x22FFB300);
                    g.fill(x - 3, 132, x + 3, 166, 0xFF6D4C41);
                    disc(g, x, 128 - flicker, 9, 0xFFFF8F00);
                    disc(g, x, 130, 5, 0xFFFFEB3B);
                }
                g.fillGradient(0, ground, width, height, 0xFF5D4037, 0xFF2E1F1A);
            } else if (type == Game.BOMB) {
                for (int k = 0; k * 62 < width; k++) {
                    int top = 90 + (k * 53) % 110, x = k * 62;
                    g.fill(x, top, x + 56, ground, k % 2 == 0 ? 0xFF1F2937 : 0xFF273244);
                    for (int wy = top + 10; wy < ground - 12; wy += 18)
                        for (int wx = x + 8; wx < x + 48; wx += 14)
                            g.fill(wx, wy, wx + 7, wy + 9, (wx * 7 + wy) % 3 == 0 ? 0xFFFFE082 : 0xFF455A64);
                }
                g.fill(0, ground, width, height, 0xFF37383D);
                for (int x = 0; x < width; x += 60) g.fill(x, ground + 30, x + 30, ground + 35, 0xFFFFD54F);
            } else if (type == Game.LAST) {
                for (int k = 0; k < 5; k++) mountain(g, k * width / 4, height, 170, 210 + k % 2 * 60, k % 2 == 0 ? 0xFF263238 : 0xFF37474F);
                for (int k = 0; k < 12; k++) {
                    int x = (int) ((k * 120 + now / 40) % (width + 160)) - 80;
                    disc(g, x, 70 + k % 3 * 14, 32, 0xDD455A64);
                    disc(g, x + 32, 76 + k % 3 * 14, 24, 0xDD546E7A);
                }
            } else if (type == Game.PVP) {
                for (int x = 0; x < width; x += 74) {
                    g.fill(x, 130, x + 70, ground, 0xFFC8B08A);
                    disc(g, x + 35, 170, 24, 0xFF5D4037);
                    g.fill(x + 11, 170, x + 59, ground - 8, 0xFF5D4037);
                }
                g.fillGradient(0, ground, width, height, 0xFFE0C58F, 0xFFB08D57);
            } else if (type == Game.ROCKET) {
                disc(g, width - 90, 90, 40, 0xFFB39DDB);
                disc(g, width - 104, 80, 9, 0xFF9575CD);
                for (int k = 0; k < 9; k++) {
                    int y = (int) ((now / 1000.0 * (50 + k * 9) + k * 131) % (height + 60)) - 30;
                    disc(g, (k * 211) % width, y, 6 + k % 3 * 4, 0xCC8D6E63);
                }
                int comet = (int) ((now / 1000.0 * 260) % (width + 600));
                for (int k = 0; k < 8; k++) disc(g, width - comet + k * 12, 60 + comet / 5 - k * 3, 8 - k, 0xAAFFF59D);
                disc(g, 90, 80, 34, 0xFFE0E0E0);
                disc(g, 80, 72, 8, 0xFFBDBDBD);
                oval(g, width / 2, height + 130, width, 210, 0xFF1565C0);
                for (int k = 0; k < 9; k++) disc(g, k * width / 8, height - 40 - (k % 3) * 9, 24, 0xFF2E7D32);
            } else if (type == Game.WHEEL) {
                for (int beam = 0; beam < 4; beam++) {
                    int x = (beam * 2 + 1) * width / 8 + (int) (Math.sin(now / 700.0 + beam) * 90);
                    mountain(g, x, height, 80, height, 0x22FFFFFF);
                }
                for (int x = 0; x < 60; x += 15) {
                    g.fill(x, 0, x + 13, height, 0xFF8E1B1B);
                    g.fill(width - x - 13, 0, width - x, height, 0xFF8E1B1B);
                }
                g.fillGradient(0, ground, width, height, 0xFF4E342E, 0xFF1B100C);
            }
        }

        private void track(GuiGraphicsExtractor g, int width, int height, double t) {
            var font = Minecraft.getInstance().font;
            int n = lanes.size(), cx = width / 2, cy = height / 2 + 14;
            int rx = width / 2 - 34, ry = height / 2 - 52, band = n * 13 + 16;
            double x = Math.max(0, Math.min(10, t));
            boolean water = type == Game.DUCK;
            oval(g, cx, cy, rx, ry, water ? 0xFF1E88E5 : 0xFFB07D4F);
            if (water) for (int k = 0; k < 70; k++) {
                double a = k * 0.0898 + System.currentTimeMillis() / 6000.0;
                int wx = cx + (int) (Math.cos(a) * (rx - 10 - k * 7 % band)), wy = cy + (int) (Math.sin(a) * (ry - 10 - k * 7 % band));
                g.fill(wx, wy, wx + 12, wy + 2, 0x66FFFFFF);
            }
            oval(g, cx, cy, rx - band, ry - band, 0xFF3E8E41);
            for (int lane = 1; lane < n; lane++)
                for (int k = 0; k < 120; k++) {
                    int lx = cx + (int) (Math.cos(k * Math.PI / 60) * (rx - 8 - lane * 13)), ly = cy + (int) (Math.sin(k * Math.PI / 60) * (ry - 8 - lane * 13));
                    g.fill(lx, ly, lx + 2, ly + 2, 0x55FFFFFF);
                }
            rail(g, cx, cy, rx, ry);
            rail(g, cx, cy, rx - band, ry - band);
            // chequered start / finish line at the bottom
            for (int step = 0; step < band; step += 6)
                for (int col = 0; col < 2; col++)
                    g.fill(cx + col * 6, cy + ry - band + step, cx + col * 6 + 6, cy + ry - band + step + 6, (step / 6 + col) % 2 == 0 ? 0xFFFFFFFF : 0xFF111111);
            List<double[]> horses = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                double q = x / (10 + ranked.indexOf(lanes.get(i)) * 0.35);
                double pos = q + 0.03 * Math.sin(x * 3 + i * 2) * (1 - q);
                double angle = Math.PI / 2 - pos * Math.PI * 2;
                horses.add(new double[]{i, cx + Math.cos(angle) * (rx - 14 - i * 13), cy + Math.sin(angle) * (ry - 14 - i * 13), Math.sin(angle), pos});
            }
            // horses nearer the bottom of the screen are drawn last
            horses.sort((a, b) -> Double.compare(a[2], b[2]));
            for (double[] horse : horses) {
                int i = (int) horse[0], hx = (int) horse[1] - 16, hy = (int) horse[2] - 18;
                boolean back = horse[3] < 0, step = t > 0 && t < 10 && ((int) (x * 10) + i) % 2 == 0;
                if (t > 0 && t < 10) for (int k = 1; k < 4; k++) disc(g, hx + (back ? 32 + k * 8 : -k * 8), hy + 20, 5 - k, 0x99E0C090);
                disc(g, hx + 16, hy + 23, 7, 0x55000000);
                String[] art = water ? DUCK_ART : step ? HORSE_B : HORSE_A;
                sprite(g, back ? mirrored(art) : art, hx, hy - (step ? 2 : 0), 2, COLORS[i % 8], false);
                head(g, lanes.get(i), hx + 10, hy - 9 - (step ? 2 : 0), 13);
                g.centeredText(font, lanes.get(i), hx + 16, hy - 19, 0xFF000000 | (COLORS[i % 8] & 0xFFFFFF));
            }
                    }

        private void arena(GuiGraphicsExtractor g, int width, int mid, double t) {
            var font = Minecraft.getInstance().font;
            int n = lanes.size(), floor = mid + 40;
            g.fill(0, floor, width, floor + 14, 0xFF8D6E63);
            g.fill(0, floor + 14, width, floor + 60, 0xFF5D4037);
            List<Integer> alive = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                int rank = ranked.indexOf(lanes.get(i));
                if (rank == 0 || t < outTime(rank)) alive.add(i);
            }
            double go = Math.max(0, Math.min(1, t / 1.2));
            for (int i = 0; i < n; i++) {
                int rank = ranked.indexOf(lanes.get(i)), base = (i * 2 + 1) * width / (n * 2), color = COLORS[i % 8];
                String name = lanes.get(i);
                int at = alive.indexOf(i);
                if (at < 0) {
                    g.fill(base - 22, floor - 8, base + 14, floor, color);
                    head(g, name, base + 12, floor - 16, 16);
                    g.centeredText(font, "X", base, floor - 22, 0xFFFF5555);
                    continue;
                }
                // fighters pair up and charge each other
                int partner = at % 2 == 0 ? at + 1 : at - 1, face = at % 2 == 0 ? 1 : -1, cx = base;
                double swing = 0;
                if (partner < alive.size()) {
                    int meet = (base + (alive.get(partner) * 2 + 1) * width / (n * 2)) / 2;
                    swing = Math.abs(Math.sin(t * 7 + at / 2));
                    cx = (int) (base + (meet - face * 26 - base) * go + face * swing * 14);
                }
                int hop = (int) (Math.abs(Math.sin(t * 9 + i)) * 6);
                boolean hit = swing > 0.9 && t > 1 && t < 10;
                int feet = floor - hop;
                if (hit) g.fill(cx - 16, feet - 60, cx + 16, feet, 0x55FF2222);
                avatar(g, name, cx, feet, 1.8f, 0);
                g.pose().pushMatrix();
                g.pose().translate(cx + face * 13, feet - 24);
                g.pose().rotate((float) (face * (swing * 1.4 - 0.5) - (face < 0 ? Math.PI / 2 : 0)));
                g.pose().scale(2, 2);
                g.item(new ItemStack(Items.DIAMOND_SWORD), -3, -13);
                g.pose().popMatrix();
                if (hit) for (int k = 0; k < 8; k++)
                    g.fill(cx + face * 26 + (int) (Math.cos(k * 0.785) * 14), feet - 34 + (int) (Math.sin(k * 0.785) * 14),
                            cx + face * 26 + (int) (Math.cos(k * 0.785) * 14) + 5, feet - 29 + (int) (Math.sin(k * 0.785) * 14), 0xFFFFEE55);
                double health = rank == 0 ? Math.max(0.3, 1 - Math.max(0, t) * 0.065)
                        : Math.max(0.05, Math.min(1, (outTime(rank) - Math.max(0, t)) / outTime(rank)));
                g.fill(cx - 18, feet - 68, cx + 18, feet - 63, 0xFF222222);
                g.fill(cx - 17, feet - 67, cx - 17 + (int) (34 * health), feet - 64, health > 0.4 ? 0xFF4CD964 : 0xFFFF3B30);
                g.centeredText(font, name, cx, floor + 18 + (i % 2) * 11, 0xFFFFFFFF);
            }
        }

        private void effects(GuiGraphicsExtractor g, int width, int height, double t) {
            var font = Minecraft.getInstance().font;
            int n = lanes.size(), mid = height / 2;
            double clock = System.currentTimeMillis() / 1000.0;
            if (type == Game.PVP) arena(g, width, mid, t);
            if (type == Game.WHEEL) {
                double p = Math.max(0, Math.min(1, t / 10));
                double offset = n * 7 * (1 - Math.pow(1 - p, 3));
                for (int k = -4; k <= 4; k++) {
                    int index = (int) Math.floor(offset) + k;
                    int cx = width / 2 + (int) ((index - offset) * 150), who = Math.floorMod(index, n);
                    boolean centre = Math.abs(cx - width / 2) < 75;
                    rounded(g, cx - 70, mid - 50, 140, 100, centre ? 0xFFFFD700 : 0xFF222233);
                    rounded(g, cx - 66, mid - 46, 132, 92, COLORS[who % 8]);
                    head(g, ranked.get(who), cx - 24, mid - 40, 48);
                    g.centeredText(font, ranked.get(who), cx, mid + 24, 0xFFFFFFFF);
                }
                for (int k = 0; k < 16; k += 2) g.fill(width / 2 - 16 + k, mid - 70 + k, width / 2 + 16 - k, mid - 68 + k, 0xFFFF3333);
                for (int k = 0; k < 24; k++)
                    disc(g, 20 + k * (width - 40) / 23, mid + 75, 5, ((int) (clock * 8) + k) % 2 == 0 ? 0xFFFFEE55 : 0xFF665522);
            }
            int total = Math.max(1, players.size());
            for (int k = 0; type != Game.RACE && type != Game.DUCK && type != Game.SPRINT && t >= 0 && k < Math.min(width / 30, players.size()); k++) {
                int jump = 0;
                head(g, players.get(k % total), 14 + k * 30, height - 58 - jump, 22);
            }
            if (t < 0) {
                g.fill(0, 0, width, height, 0xB0000000);
                for (int i = 0; i < n; i++) {
                    int cx = (i * 2 + 1) * width / (n * 2), drop = (int) (Math.max(0, -t - 2.4 + i * 0.07) * 300);
                    rounded(g, cx - 34, mid - 34 - drop, 68, 68, COLORS[i % 8]);
                    head(g, lanes.get(i), cx - 28, mid - 28 - drop, 56);
                    g.centeredText(font, lanes.get(i), cx, mid + 42 - drop, 0xFFFFFFFF);
                }
            }
            if (type == Game.BALLOON || type == Game.HOLD) {
                int target = type == Game.BALLOON ? mid - 20 : mid - 40;
                for (int i = 0; i < n; i++) {
                    int rank = ranked.indexOf(lanes.get(i));
                    if (rank == 0) continue;
                    double d = t - outTime(rank);
                    int cx = (i * 2 + 1) * width / (n * 2), dir = i % 2 == 0 ? 1 : -1, from = dir == 1 ? -60 : width + 60;
                    if (d > -1.3 && d <= 0) {
                        double p = 1 + d / 1.3;
                        bird(g, (int) (from + (cx - dir * 14 - from) * p), (int) (40 + (target - 40) * p * p), dir, clock * 18, 0xFFB03030);
                    } else if (d > 0 && d < 1.2) {
                        bird(g, cx + (int) (dir * d * 320), target - (int) (d * 180), dir, clock * 18, 0xFFB03030);
                        for (int k = 0; k < 8; k++)
                            g.fill(cx + (int) (Math.cos(k * 0.785) * d * 60), target + (int) (Math.sin(k * 0.785) * d * 60 + d * d * 90),
                                    cx + (int) (Math.cos(k * 0.785) * d * 60) + 7, target + (int) (Math.sin(k * 0.785) * d * 60 + d * d * 90) + 4, COLORS[i % 8]);
                    }
                }
            }
            if (type == Game.LAVA || type == Game.LAST || type == Game.CHESTS || type == Game.BOMB) {
                for (int i = 0; i < n; i++) {
                    int rank = ranked.indexOf(lanes.get(i));
                    if (rank == 0) continue;
                    double d = t - outTime(rank);
                    int cx = (i * 2 + 1) * width / (n * 2);
                    if (type == Game.LAVA && d > -0.9 && d < 0) {
                        int y = (int) ((1 + d / 0.9) * (mid + 10));
                        for (int k = 4; k >= 0; k--) disc(g, cx, y - k * 11, 14 - k * 2, k == 0 ? 0xFFFF5500 : 0x99FFAA00);
                    }
                    if (type == Game.LAST && d > -0.1 && d < 0.35) {
                        g.fill(0, 0, width, height, 0x33FFFFFF);
                        bolt(g, cx, mid + 20);
                    }
                    if (type == Game.CHESTS && d > -0.7 && d < 0.25) {
                        int y = mid - 45 - (int) (Math.max(0, -d) * 200);
                        g.fill(cx - 3, y - 45, cx + 3, y, 0xFF8B5A2B);
                        g.fill(cx - 18, y - 4, cx + 18, y + 18, 0xFF9E9E9E);
                    }
                    if (type == Game.BOMB && d > 0 && d < 0.45) {
                        disc(g, cx, mid + 5, (int) (d * 130), 0xAAFF6A00);
                        disc(g, cx, mid + 5, (int) (d * 70), 0xCCFFEE55);
                    }
                }
            }
            if (type == Game.LAVA) for (int k = 0; k < 40; k++) {
                double rise = (clock * (0.3 + k % 5 * 0.1) + k * 0.37) % 1;
                disc(g, (k * 97) % width, height - (int) (rise * 120), 3 + k % 4, rise < 0.5 ? 0xCCFF7700 : 0x66FFAA00);
            }
            if (type == Game.LAST) for (int k = 0; k < 90; k++) {
                int y = (int) ((clock * 500 + k * 53) % height), x = (k * 89) % width;
                g.fill(x, y, x + 1, y + 9, 0x8899CCFF);
            }
        }

        private double x0(double t, int lane) {
            return Math.max(0, Math.min(10, t)) / (10 + ranked.indexOf(lanes.get(lane)) * 0.35);
        }

        // closes by itself, the winner is in chat
        @Override
        public void tick() {
            double t = time();
            ticks++;
            int second = (int) Math.ceil(-t);
            if (t < 0 && second != lastSecond) {
                lastSecond = second;
                play(4);
            }
            if (t >= 0 && lastSecond > 0) {
                lastSecond = 0;
                play(1);
            }
            if (elimination()) {
                int gone = 0;
                for (int rank = 1; rank < ranked.size(); rank++) if (t >= outTime(rank)) gone++;
                if (gone > outs) {
                    outs = gone;
                    news = "OUT: " + ranked.get(ranked.size() - gone);
                    shakeAt = System.currentTimeMillis();
                    play(5);
                }
            }
            if (winSound && t >= 10 && lastSecond == 0) {
                lastSecond = -1;
            }
            // drum roll that gets faster near the end
            if (t > 0 && t < 10 && ticks % (t > 7 ? 3 : 8) == 0) play(6);
            if (System.currentTimeMillis() - began > (6 + gameSeconds + (podium ? 7 : 0)) * 1000L) Minecraft.getInstance().gui.setScreen(null);
        }

        private boolean dragging;
        private double dragX, dragY;

        private boolean sizing;
        private long escAt;

        @Override
        public void onClose() {
            if (done || System.currentTimeMillis() - escAt < 2500) super.onClose();
            else escAt = System.currentTimeMillis();
        }

        private void drawPodium(GuiGraphicsExtractor g) {
            var font = Minecraft.getInstance().font;
            long now = System.currentTimeMillis();
            float real = (float) Minecraft.getInstance().getWindow().getGuiScale();
            int width = (int) (this.width * real), height = (int) (this.height * real);
            g.pose().pushMatrix();
            g.pose().scale(1 / real, 1 / real);
            camera(width, height, Math.sin(now / 2400.0) * 0.28, 4.5, 15);
            sky(g, width, height, 0xFFB06AB3, 0xFFFFD194, 0xFF6D4C7D);
            sea(g, false, -0.6);
            double[] x = {0, -4.2, 4.2}, tall = {2.6, 1.7, 1.1};
            int[] colors = {0xFFFFC400, 0xFFCFD8DC, 0xFFCD7F32};
            // spotlights
            for (int k = 0; k < 3; k++) {
                double[] low = project(x[k], tall[k], 0);
                double beam = low[0] + Math.sin(now / 900.0 + k * 2) * 60;
                polygon(g, new double[][]{{beam - 8, 0}, {beam + 8, 0}, {low[0] + low[2] * 1.6, low[1]}, {low[0] - low[2] * 1.6, low[1]}}, 0x30FFFFFF);
            }
            for (int place = Math.min(3, ranked.size()) - 1; place >= 0; place--) {
                block(g, "quartz_block_side", x[place] - 1.7, 0, -1.4, x[place] + 1.7, tall[place], 1.4, 0xFFFFFFFF);
                String metal = place == 0 ? "gold_block" : place == 1 ? "iron_block" : "copper_block";
                block(g, metal, x[place] - 1.85, tall[place], -1.55, x[place] + 1.85, tall[place] + 0.3, 1.55, 0xFFFFFFFF);
                block(g, metal, x[place] - 0.6, tall[place] * 0.25, -1.48, x[place] + 0.6, tall[place] * 0.75, -1.4, 0xFFFFFFFF);
                double jump = Math.abs(Math.sin(now / 200.0 + place * 1.3)) * (1.1 - place * 0.25);
                actor(g, ranked.get(place), x[place], tall[place] + 0.3 + jump, 0, now / 95.0 + place, colors[place]);
            }
            for (int i = 0; confetti && i < 170; i++) {
                int cx = (i * 97 + (int) (Math.sin(now / 300.0 + i) * 10)) % Math.max(1, width);
                int cy = (int) ((now / (6 + i % 6) + i * 41) % Math.max(1, height));
                int wide = 2 + (int) (Math.abs(Math.sin(now / 110.0 + i)) * 4);
                g.fill(cx, cy, cx + wide, cy + 4, THEMES[i % THEMES.length]);
            }
            label(g, "Press ESC to close", width / 2.0, height - 12 * ui(), 1, 0xFFFFFFFF);
            g.pose().popMatrix();
        }

        private float boardX() { return Math.max(0, Math.min(width - 70 * bs[6], bx[6] * width)); }
        private float boardY() { return Math.max(0, Math.min(height - 28 * bs[6], by[6] * height)); }

        private List<String> standings(double t) {
            List<String> names = new ArrayList<>(lanes);
            if (type == Game.RACE || type == Game.DUCK || type == Game.ROCKET || type == Game.SPRINT) {
                double x = Math.max(0, Math.min(10, t));
                names.sort(Comparator.comparingDouble(name -> {
                    double q = x / (10 + ranked.indexOf(name) * 0.35);
                    return -(q + 0.03 * Math.sin(x * 3 + lanes.indexOf(name) * 2) * (1 - q));
                }));
            } else if (elimination()) {
                // players still in come first, in lane order so the winner isn't given away
                names.sort(Comparator.comparingInt(name -> ranked.indexOf(name) > 0 && t >= outTime(ranked.indexOf(name)) ? 1 : 0));
            }
            return names;
        }

        private void drawBoard(GuiGraphicsExtractor g, double t) {
            var font = Minecraft.getInstance().font;
            float x = boardX(), y = boardY();
            g.pose().pushMatrix();
            g.pose().translate(x, y);
            g.pose().scale(bs[6] * 0.5f, bs[6] * 0.5f);
            order(g, standings(t));
            g.pose().popMatrix();
        }

        @Override
        public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
            double dx = event.x() - boardX(), dy = event.y() - boardY();
                        double w = 70 * bs[6], h = 28 * bs[6];
            if (dx < 0 || dy < 0 || dx >= w || dy >= h) return false;
            if (dx >= w - 8 && dy >= h - 8) sizing = true;
            else {
                dragging = true;
                dragX = event.x() - bx[6] * width;
                dragY = event.y() - by[6] * height;
            }
            return true;
        }

        @Override
        public boolean mouseReleased(MouseButtonEvent event) {
            dragging = false;
            sizing = false;
            save();
            return true;
        }

        @Override
        public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
            double dx = mouseX - boardX(), dy = mouseY - boardY();
            if (dx < 0 || dy < 0 || dx >= 70 * bs[6] || dy >= 28 * bs[6]) return false;
            bs[6] = Math.max(0.5f, Math.min(3f, bs[6] + (float) Math.signum(scrollY) * 0.1f));
            save();
            return true;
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
