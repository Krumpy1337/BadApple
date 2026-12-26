package com.krumpy1337.badapple.Local.NPC;

import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Serializable definition for a placed BadApple NPC (Mannequin, Villager, or Mob).
 */
public final class NpcDefinition {
    public enum VisualType {
        PLAYER,
        VILLAGER,
        MOB
    }

    public enum NpcRole {
        SHOPKEEPER,
        QUEST_STORY,
        TELEPORTER,
        ACTION
    }

    public record DialogueChoice(String label, String responseText, String actionType, String actionTarget) {}

    private final String id;
    private String displayName;
    private String subtitle;
    private String worldName;
    private double x;
    private double y;
    private double z;
    private float yaw;
    private float pitch;

    private VisualType visualType = VisualType.PLAYER;
    private String skinName = "MHF_Villager";
    private String villagerProfession = "LIBRARIAN";
    private String villagerBiome = "PLAINS";
    private String mobType = "ALLAY";
    private boolean lookAtPlayer = true;

    private ItemStack mainHand;
    private ItemStack offHand;
    private ItemStack helmet;
    private ItemStack chestplate;
    private ItemStack leggings;
    private ItemStack boots;

    private NpcRole role = NpcRole.SHOPKEEPER;
    private String shopId = "general_store";

    private String questId = "";
    private List<String> greetingLines = new ArrayList<>();
    private List<DialogueChoice> choices = new ArrayList<>();

    private String targetServer = "";
    private String warpWorld = "";
    private double warpX;
    private double warpY;
    private double warpZ;
    private float warpYaw;
    private float warpPitch;

    private String actionType = "OPEN_MENU";
    private String actionValue = "cosmetics";

    public NpcDefinition(String id) {
        this.id = id.trim().toLowerCase(Locale.ROOT);
        this.displayName = "&a" + id;
        this.subtitle = "&7Right-click to interact";
    }

    public String getId() { return id; }

    public String getDisplayName() { return displayName; }
    public void setDisplayName(String displayName) { this.displayName = displayName == null ? id : displayName; }

    public String getSubtitle() { return subtitle; }
    public void setSubtitle(String subtitle) { this.subtitle = subtitle == null ? "" : subtitle; }

    public String getWorldName() { return worldName; }
    public void setWorldName(String worldName) { this.worldName = worldName; }

    public double getX() { return x; }
    public void setX(double x) { this.x = x; }

    public double getY() { return y; }
    public void setY(double y) { this.y = y; }

    public double getZ() { return z; }
    public void setZ(double z) { this.z = z; }

    public float getYaw() { return yaw; }
    public void setYaw(float yaw) { this.yaw = yaw; }

    public float getPitch() { return pitch; }
    public void setPitch(float pitch) { this.pitch = pitch; }

    public VisualType getVisualType() { return visualType; }
    public void setVisualType(VisualType visualType) {
        this.visualType = visualType == null ? VisualType.PLAYER : visualType;
    }

    public String getSkinName() { return skinName; }
    public void setSkinName(String skinName) {
        this.skinName = (skinName == null || skinName.isBlank()) ? "MHF_Villager" : skinName.trim();
    }

    public String getVillagerProfession() { return villagerProfession; }
    public void setVillagerProfession(String villagerProfession) {
        this.villagerProfession = (villagerProfession == null || villagerProfession.isBlank()) ? "LIBRARIAN" : villagerProfession.trim().toUpperCase(Locale.ROOT);
    }

    public String getVillagerBiome() { return villagerBiome; }
    public void setVillagerBiome(String villagerBiome) {
        this.villagerBiome = (villagerBiome == null || villagerBiome.isBlank()) ? "PLAINS" : villagerBiome.trim().toUpperCase(Locale.ROOT);
    }

    public String getMobType() { return mobType; }
    public void setMobType(String mobType) {
        this.mobType = (mobType == null || mobType.isBlank()) ? "ALLAY" : mobType.trim().toUpperCase(Locale.ROOT);
    }

    public boolean isLookAtPlayer() { return lookAtPlayer; }
    public void setLookAtPlayer(boolean lookAtPlayer) { this.lookAtPlayer = lookAtPlayer; }

    public ItemStack getMainHand() { return mainHand; }
    public void setMainHand(ItemStack mainHand) { this.mainHand = mainHand; }

    public ItemStack getOffHand() { return offHand; }
    public void setOffHand(ItemStack offHand) { this.offHand = offHand; }

    public ItemStack getHelmet() { return helmet; }
    public void setHelmet(ItemStack helmet) { this.helmet = helmet; }

    public ItemStack getChestplate() { return chestplate; }
    public void setChestplate(ItemStack chestplate) { this.chestplate = chestplate; }

    public ItemStack getLeggings() { return leggings; }
    public void setLeggings(ItemStack leggings) { this.leggings = leggings; }

    public ItemStack getBoots() { return boots; }
    public void setBoots(ItemStack boots) { this.boots = boots; }

    public NpcRole getRole() { return role; }
    public void setRole(NpcRole role) { this.role = role == null ? NpcRole.SHOPKEEPER : role; }

    public String getShopId() { return shopId; }
    public void setShopId(String shopId) { this.shopId = shopId == null ? "" : shopId.trim().toLowerCase(Locale.ROOT); }

    public String getQuestId() { return questId; }
    public void setQuestId(String questId) { this.questId = questId == null ? "" : questId.trim().toLowerCase(Locale.ROOT); }

    public List<String> getGreetingLines() { return greetingLines; }
    public void setGreetingLines(List<String> greetingLines) {
        this.greetingLines = greetingLines == null ? new ArrayList<>() : new ArrayList<>(greetingLines);
    }

    public List<DialogueChoice> getChoices() { return choices; }
    public void setChoices(List<DialogueChoice> choices) {
        this.choices = choices == null ? new ArrayList<>() : new ArrayList<>(choices);
    }

    public String getTargetServer() { return targetServer; }
    public void setTargetServer(String targetServer) { this.targetServer = targetServer == null ? "" : targetServer.trim(); }

    public String getWarpWorld() { return warpWorld; }
    public void setWarpWorld(String warpWorld) { this.warpWorld = warpWorld == null ? "" : warpWorld.trim(); }

    public double getWarpX() { return warpX; }
    public void setWarpX(double warpX) { this.warpX = warpX; }

    public double getWarpY() { return warpY; }
    public void setWarpY(double warpY) { this.warpY = warpY; }

    public double getWarpZ() { return warpZ; }
    public void setWarpZ(double warpZ) { this.warpZ = warpZ; }

    public float getWarpYaw() { return warpYaw; }
    public void setWarpYaw(float warpYaw) { this.warpYaw = warpYaw; }

    public float getWarpPitch() { return warpPitch; }
    public void setWarpPitch(float warpPitch) { this.warpPitch = warpPitch; }

    public String getActionType() { return actionType; }
    public void setActionType(String actionType) {
        this.actionType = (actionType == null || actionType.isBlank()) ? "OPEN_MENU" : actionType.trim().toUpperCase(Locale.ROOT);
    }

    public String getActionValue() { return actionValue; }
    public void setActionValue(String actionValue) { this.actionValue = actionValue == null ? "" : actionValue.trim(); }
}
