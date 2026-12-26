package com.example.autocoal;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterClientCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.loading.FMLPaths;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Mod("autocoal")
public class AutoCoal {

    // Your GitHub repository (it must be public for updates to work)
    static final String REPO = "Dopeinterstice/autocoal";

    static boolean enabled = false;
    static boolean openMenu = false;

    static void toggle() {
        enabled = !enabled;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            mc.player.displayClientMessage(
                    Component.literal("AutoOre " + (enabled ? "ON" : "OFF")), true);
        }
    }

    @Mod.EventBusSubscriber(modid = "autocoal", value = Dist.CLIENT)
    public static class Ticker {
        private static int timer = 0;
        private static int cooldown = 0;
        private static int waiting = 0;
        private static boolean opened = false;
        private static boolean cleaned = false;

        // Each item here is crafted 9 -> 1 into the block at the same position
        private static final Item[] ORES = {
                Items.COAL, Items.DIAMOND, Items.EMERALD, Items.REDSTONE, Items.LAPIS_LAZULI,
                Items.RAW_IRON, Items.RAW_GOLD, Items.RAW_COPPER,
                Items.IRON_INGOT, Items.GOLD_INGOT, Items.COPPER_INGOT, Items.NETHERITE_INGOT};
        private static final Item[] BLOCKS = {
                Items.COAL_BLOCK, Items.DIAMOND_BLOCK, Items.EMERALD_BLOCK, Items.REDSTONE_BLOCK, Items.LAPIS_BLOCK,
                Items.RAW_IRON_BLOCK, Items.RAW_GOLD_BLOCK, Items.RAW_COPPER_BLOCK,
                Items.IRON_BLOCK, Items.GOLD_BLOCK, Items.COPPER_BLOCK, Items.NETHERITE_BLOCK};
        private static final String[] RECIPES = {
                "coal_block", "diamond_block", "emerald_block", "redstone_block", "lapis_block",
                "raw_iron_block", "raw_gold_block", "raw_copper_block",
                "iron_block", "gold_block", "copper_block", "netherite_block"};

        @SubscribeEvent
        public static void registerCommands(RegisterClientCommandsEvent event) {
            event.getDispatcher().register(Commands.literal("autoore")
                    .executes(context -> {
                        toggle();
                        return 1;
                    })
                    .then(Commands.literal("menu").executes(context -> {
                        openMenu = true; // opened on the next tick, after chat closes
                        return 1;
                    })));
        }

        @SubscribeEvent
        public static void onTick(TickEvent.ClientTickEvent event) {
            if (event.phase != TickEvent.Phase.END) return;

            if (!cleaned) {
                cleaned = true;
                Updater.removeOldJars();
            }

            Minecraft mc = Minecraft.getInstance();
            if (mc.player == null || mc.level == null || mc.gameMode == null) return;

            if (openMenu && mc.screen == null) {
                openMenu = false;
                mc.setScreen(new Menu());
                return;
            }

            if (!enabled || ++timer < 10) return;
            timer = 0;
            if (cooldown > 0) cooldown--;

            // No container open: send /craft when any ore reaches 64
            if (mc.player.containerMenu == mc.player.inventoryMenu) {
                opened = false;
                AbstractContainerMenu inv = mc.player.inventoryMenu;
                boolean full = false;
                for (Item ore : ORES) {
                    if (count(inv, ore, 9) >= 64) full = true;
                }
                if (mc.screen == null && cooldown == 0 && full) {
                    mc.player.connection.sendCommand("craft");
                    waiting = 10;
                    cooldown = 60; // at least 30 seconds between commands
                } else if (waiting > 0) {
                    waiting--;
                }
                return;
            }

            if (!(mc.player.containerMenu instanceof CraftingMenu menu)) return;
            if (waiting > 0) {
                opened = true;
                waiting = 0;
            }

            // Slot 0 is the result: take it if it is one of our blocks
            ItemStack result = menu.getSlot(0).getItem();
            for (Item block : BLOCKS) {
                if (result.is(block)) {
                    mc.gameMode.handleInventoryMouseClick(
                            menu.containerId, 0, 0, ClickType.QUICK_MOVE, mc.player);
                    return;
                }
            }
            for (int i = 0; i < ORES.length; i++) {
                if (count(menu, ORES[i], 10) >= 9) {
                    place(mc, menu, RECIPES[i]);
                    return;
                }
            }
            if (opened) mc.player.closeContainer();
        }

        // Counts an item in the 36 inventory and hotbar slots, starting at "first"
        private static int count(AbstractContainerMenu menu, Item item, int first) {
            int total = 0;
            for (int slot = first; slot < first + 36; slot++) {
                ItemStack stack = menu.getSlot(slot).getItem();
                if (stack.is(item)) total += stack.getCount();
            }
            return total;
        }

        private static void place(Minecraft mc, CraftingMenu menu, String recipeName) {
            mc.level.getRecipeManager()
                    .byKey(new ResourceLocation("minecraft", recipeName))
                    .ifPresent(recipe -> mc.gameMode.handlePlaceRecipe(menu.containerId, recipe, true));
        }
    }

    static class Menu extends Screen {
        private Button install;

        Menu() {
            super(Component.literal("AutoOre"));
        }

        @Override
        protected void init() {
            int x = width / 2 - 100;
            int y = height / 2 - 40;
            addRenderableWidget(Button.builder(Component.literal("Turn on / off"), b -> toggle())
                    .bounds(x, y, 200, 20).build());
            addRenderableWidget(Button.builder(Component.literal("Check for update"), b -> Updater.check())
                    .bounds(x, y + 24, 200, 20).build());
            install = addRenderableWidget(Button.builder(Component.literal("Install update"), b -> Updater.install())
                    .bounds(x, y + 48, 200, 20).build());
            addRenderableWidget(Button.builder(Component.literal("Close"), b -> onClose())
                    .bounds(x, y + 72, 200, 20).build());
        }

        @Override
        public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
            install.active = Updater.url != null && !Updater.busy;
            super.render(g, mouseX, mouseY, partial);
            int cx = width / 2;
            int y = height / 2 - 40;
            g.drawCenteredString(font, "AutoOre " + Updater.current() + (enabled ? " - ON" : " - OFF"),
                    cx, y - 20, 0xFFFFFF);
            g.drawCenteredString(font, Updater.status, cx, y + 100, 0xFFFF55);
        }

        @Override
        public boolean isPauseScreen() {
            return false;
        }
    }

    static class Updater {
        static volatile String status = "";
        static volatile String url = null;
        static volatile boolean busy = false;
        private static String latest = "";

        private static final HttpClient HTTP = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NORMAL).build();

        static String current() {
            return ModList.get().getModContainerById("autocoal")
                    .map(c -> c.getModInfo().getVersion().toString()).orElse("?");
        }

        // Versions look like 1.N.0, where N is the GitHub build number
        static int number(String version) {
            Matcher m = Pattern.compile("1\\.(\\d+)\\.0").matcher(version);
            return m.find() ? Integer.parseInt(m.group(1)) : 0;
        }

        static void check() {
            if (busy) return;
            busy = true;
            url = null;
            status = "Checking...";
            CompletableFuture.runAsync(() -> {
                try {
                    HttpRequest request = HttpRequest.newBuilder(
                            URI.create("https://api.github.com/repos/" + REPO + "/releases/latest")).build();
                    HttpResponse<String> response = HTTP.send(request, HttpResponse.BodyHandlers.ofString());
                    if (response.statusCode() != 200) {
                        status = "Check failed (error " + response.statusCode() + ")";
                        return;
                    }
                    JsonObject release = JsonParser.parseString(response.body()).getAsJsonObject();
                    latest = release.get("tag_name").getAsString().substring(1);
                    if (number(latest) > number(current())) {
                        url = release.getAsJsonArray("assets").get(0).getAsJsonObject()
                                .get("browser_download_url").getAsString();
                        status = "Update available: " + latest;
                    } else {
                        status = "You have the latest version";
                    }
                } catch (Exception e) {
                    status = "Check failed: " + e.getClass().getSimpleName();
                } finally {
                    busy = false;
                }
            });
        }

        static void install() {
            String link = url;
            if (busy || link == null) return;
            busy = true;
            status = "Downloading...";
            CompletableFuture.runAsync(() -> {
                try {
                    Path mods = FMLPaths.MODSDIR.get();
                    Path part = mods.resolve("autocoal-download.part");
                    HttpResponse<Path> response = HTTP.send(
                            HttpRequest.newBuilder(URI.create(link)).build(),
                            HttpResponse.BodyHandlers.ofFile(part));
                    if (response.statusCode() != 200) {
                        status = "Download failed (error " + response.statusCode() + ")";
                        return;
                    }
                    Files.move(part, mods.resolve("autocoal-" + latest + ".jar"),
                            StandardCopyOption.REPLACE_EXISTING);
                    url = null;
                    status = "Installed " + latest + ". Restart Minecraft.";
                } catch (Exception e) {
                    status = "Download failed: " + e.getClass().getSimpleName();
                } finally {
                    busy = false;
                }
            });
        }

        // After a restart, delete the older versions of this mod
        static void removeOldJars() {
            int now = number(current());
            try (var files = Files.newDirectoryStream(FMLPaths.MODSDIR.get(), "autocoal-*.jar")) {
                for (Path file : files) {
                    String name = file.getFileName().toString();
                    int n = number(name);
                    if (name.equals("autocoal-1.0.0.jar") ? now > 0 : n > 0 && n < now) {
                        Files.deleteIfExists(file);
                    }
                }
            } catch (Exception ignored) {
                // A file that is in use stays; Forge loads the newest one
            }
        }
    }
}
