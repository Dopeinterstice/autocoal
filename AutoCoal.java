package com.example.autocoal;

import net.minecraft.client.Minecraft;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterClientCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod("autocoal")
public class AutoCoal {

    @Mod.EventBusSubscriber(modid = "autocoal", value = Dist.CLIENT)
    public static class Ticker {
        private static int timer = 0;
        private static int cooldown = 0;
        private static int waiting = 0;
        private static boolean opened = false;
        private static boolean enabled = false;

        // Adds /autocoal as a client command, so it is handled by your game only
        @SubscribeEvent
        public static void registerCommands(RegisterClientCommandsEvent event) {
            event.getDispatcher().register(Commands.literal("autocoal").executes(context -> {
                toggle(Minecraft.getInstance());
                return 1;
            }));
        }

        private static void toggle(Minecraft mc) {
            enabled = !enabled;
            mc.player.displayClientMessage(
                    Component.literal("AutoCoal " + (enabled ? "ON" : "OFF")), true);
        }

        @SubscribeEvent
        public static void onTick(TickEvent.ClientTickEvent event) {
            if (event.phase != TickEvent.Phase.END) return;

            Minecraft mc = Minecraft.getInstance();
            if (mc.player == null || mc.level == null || mc.gameMode == null) return;

            if (!enabled || ++timer < 10) return;
            timer = 0;

            if (cooldown > 0) cooldown--;

            // No container open: send /craft once you have 9 full stacks of coal
            if (mc.player.containerMenu == mc.player.inventoryMenu) {
                opened = false;
                int total = 0;
                // Slots 9-44 are your main inventory and hotbar
                for (int slot = 9; slot <= 44; slot++) {
                    ItemStack stack = mc.player.inventoryMenu.getSlot(slot).getItem();
                    if (stack.is(Items.COAL)) total += stack.getCount();
                }
                if (mc.screen == null && cooldown == 0 && total >= 9 * 64) {
                    mc.player.connection.sendCommand("craft");
                    waiting = 10;  // allow 5 seconds for the menu to open
                    cooldown = 60; // at least 30 seconds between commands
                } else if (waiting > 0) {
                    waiting--;
                }
                return;
            }

            if (!(mc.player.containerMenu instanceof CraftingMenu menu)) return;

            // Remember whether this table was opened by /craft
            if (waiting > 0) {
                opened = true;
                waiting = 0;
            }

            // Slot 0 is the result: take it if it is ready
            if (menu.getSlot(0).getItem().is(Items.COAL_BLOCK)) {
                mc.gameMode.handleInventoryMouseClick(
                        menu.containerId, 0, 0, ClickType.QUICK_MOVE, mc.player);
                return;
            }

            // Slots 10-45 are your inventory while the table is open
            int coal = 0;
            for (int slot = 10; slot <= 45; slot++) {
                ItemStack stack = menu.getSlot(slot).getItem();
                if (stack.is(Items.COAL)) coal += stack.getCount();
            }
            if (coal < 9) {
                // Finished: close the menu, but only if the mod opened it
                if (opened) mc.player.closeContainer();
                return;
            }

            // Same as shift-clicking the recipe in the recipe book
            mc.level.getRecipeManager()
                    .byKey(new ResourceLocation("minecraft", "coal_block"))
                    .ifPresent(recipe -> mc.gameMode.handlePlaceRecipe(menu.containerId, recipe, true));
        }
    }
}
