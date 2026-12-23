package de.invzaehler;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;

/** Liest nur mit: Diese Mod sendet weder Befehle noch Klicks an den Server. */
public class InvZaehlerClient implements ClientModInitializer {
    private String pendingName;
    private long pendingUntil;
    private Screen tracked;
    private String trackedName;
    private int ticks;

    @Override
    public void onInitializeClient() {
        Dashboard dashboard = new Dashboard(8765);
        dashboard.start();

        // Merkt sich den Namen, wenn DU /invsee <Name> eingibst.
        ClientSendMessageEvents.COMMAND.register(command -> {
            String[] parts = command.trim().split("\\s+");
            if (parts.length < 2) return;
            String cmd = parts[0].toLowerCase(Locale.ROOT);
            if (cmd.equals("invsee") || cmd.equals("einvsee")) {
                pendingName = parts[1];
                pendingUntil = System.currentTimeMillis() + 3000;
            }
        });

        ClientTickEvents.END_CLIENT_TICK.register(client -> tick(client, dashboard));
    }

    private void tick(Minecraft client, Dashboard dashboard) {
        if (!(client.screen instanceof AbstractContainerScreen<?> screen)
                || client.screen instanceof InventoryScreen
                || client.screen instanceof CreativeModeInventoryScreen) {
            tracked = null;
            return;
        }
        if (screen != tracked) {
            if (pendingName == null || System.currentTimeMillis() > pendingUntil) return;
            tracked = screen;
            trackedName = pendingName;
            pendingName = null;
            ticks = 0;
        }
        ticks++;

        int totems = 0;
        int crystals = 0;
        List<Dashboard.Item> items = new ArrayList<>();
        for (Slot slot : screen.getMenu().slots) {
            if (slot.container instanceof Inventory) continue; // dein eigenes Inventar
            ItemStack stack = slot.getItem();
            if (stack.isEmpty()) continue;
            if (stack.is(Items.TOTEM_OF_UNDYING)) totems += stack.getCount();
            if (stack.is(Items.END_CRYSTAL)) crystals += stack.getCount();
            items.add(describe(stack));
        }
        // Kurz warten, bis der Server den Inhalt geschickt hat.
        if (!items.isEmpty() || ticks >= 10) dashboard.update(trackedName, totems, crystals, items);
    }

    private static Dashboard.Item describe(ItemStack stack) {
        String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
        boolean armor = id.endsWith("_helmet") || id.endsWith("_chestplate")
                || id.endsWith("_leggings") || id.endsWith("_boots") || id.equals("elytra");
        int durability = stack.isDamageableItem()
                ? (stack.getMaxDamage() - stack.getDamageValue()) * 100 / stack.getMaxDamage()
                : -1;
        List<String> enchants = new ArrayList<>();
        for (var e : stack.getEnchantments().entrySet()) {
            enchants.add(Enchantment.getFullname(e.getKey(), e.getIntValue()).getString());
        }
        return new Dashboard.Item(stack.getHoverName().getString(), stack.getCount(),
                durability, String.join(", ", enchants), armor);
    }
}
