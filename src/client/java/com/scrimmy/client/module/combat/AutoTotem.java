package com.scrimmy.client.module.combat;

import com.scrimmy.client.island.IslandManager;
import com.scrimmy.client.island.IslandQueue;
import com.scrimmy.client.module.Category;
import com.scrimmy.client.module.Module;
import com.scrimmy.client.setting.BooleanSetting;
import com.scrimmy.client.setting.ModeSetting;
import com.scrimmy.client.setting.NumberSetting;
import com.scrimmy.client.util.TotemSearch;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.Items;

public final class AutoTotem extends Module {
    private static final int LOW_TOTEMS = 2;
    public final ModeSetting mode = add(new ModeSetting("mode", "Mode", "Always", "Always", "Health threshold"));
    public final NumberSetting health = add(new NumberSetting("health", "Health threshold", 12, 1, 40, 1));
    public final NumberSetting delay = add(new NumberSetting("delay", "Delay (ticks)", 4, 0, 20, 1));
    public final BooleanSetting inventoryClosed = add(new BooleanSetting("inventoryClosed", "Inventory closed only", true));
    private int cooldown;
    private long inventoryToken = -1;
    private LocalPlayer inventoryPlayer;
    private ClientLevel inventoryWorld;
    private int previousTotems;

    public AutoTotem() {
        super("AutoTotem", "Moves a totem to the offhand", Category.COMBAT);
        mode.tooltip("Always hold a totem, or only when health is low.");
        health.tooltip("Equip a totem below this health level.");
        delay.tooltip("Wait this many game ticks between swaps.");
        inventoryClosed.tooltip("Only swap when no screen is open.");
    }
    @Override protected void onEnable() { cooldown = 0; inventoryToken = -1; }
    @Override protected void onDisable() { cooldown = 0; clearInventorySample(); }

    @Override public void onTick(Minecraft client) {
        if (client.player == null || client.gameMode == null || client.level == null) {
            clearInventorySample();
            return;
        }
        updateTotemNotice(client.player, client.level);
        if (cooldown > 0) { cooldown--; return; }
        if (inventoryClosed.get() && client.screen != null) return;
        if (client.player.containerMenu != client.player.inventoryMenu) return;
        if (client.player.getOffhandItem().is(Items.TOTEM_OF_UNDYING)) return;
        if (mode.get().equals("Health threshold") && client.player.getHealth() > health.get()) return;

        int source = TotemSearch.find(true,
            slot -> client.player.inventoryMenu.getSlot(slot).getItem().is(Items.TOTEM_OF_UNDYING));
        if (source < 0) return;
        // SWAP with hotbar button 40 means the offhand, and sends one server click.
        client.gameMode.handleInventoryMouseClick(client.player.inventoryMenu.containerId, source, 40, ClickType.SWAP, client.player);
        int base = delay.get().intValue();
        cooldown = base;
    }

    private void updateTotemNotice(LocalPlayer player, ClientLevel world) {
        long token = IslandManager.deliveryToken(IslandManager.AUTO_TOTEM);
        if (token < 0) {
            if (inventoryPlayer != null) clearInventorySample();
            return;
        }
        int count = 0;
        var inventory = player.getInventory();
        // The player inventory includes the offhand.
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            var stack = inventory.getItem(i);
            if (stack.is(Items.TOTEM_OF_UNDYING)) count += stack.getCount();
        }
        boolean sameInventory = inventoryToken == token && inventoryPlayer == player && inventoryWorld == world;
        int previous = previousTotems;
        inventoryToken = token;
        inventoryPlayer = player;
        inventoryWorld = world;
        previousTotems = count;
        if (!sameInventory || count >= previous) return;
        if (count == 0) {
            IslandManager.post("AutoTotem:reserve", IslandManager.AUTO_TOTEM, IslandQueue.Type.DANGER,
                    "No totems", "0 remaining", null, IslandManager.CRITICAL_PRIORITY, 0, 0);
        } else if (count <= LOW_TOTEMS && previous > LOW_TOTEMS) {
            IslandManager.post("AutoTotem:reserve", IslandManager.AUTO_TOTEM, IslandQueue.Type.WARNING,
                    "Low totems", count + " remaining", null, IslandManager.WARNING_PRIORITY, 0, 0);
        }
    }

    private void clearInventorySample() {
        inventoryToken = -1;
        inventoryPlayer = null;
        inventoryWorld = null;
    }
}
