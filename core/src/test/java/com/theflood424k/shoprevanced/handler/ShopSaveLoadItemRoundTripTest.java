package com.theflood424k.shoprevanced.handler;

import com.theflood424k.shoprevanced.shop.AbstractShop;
import com.theflood424k.shoprevanced.shop.ShopType;
import com.theflood424k.shoprevanced.testsupport.BaseMockBukkitTest;
import com.theflood424k.shoprevanced.util.ItemStackUtils;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemLore;
import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.type.WallSign;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * D17: shop items must round-trip through {@code ShopSaveLoad} component-identical so a
 * delivered VoteKey stacks with genuine PhoenixCrates keys.
 * <p>
 * Coverage:
 * <ul>
 *   <li>legacy YAML-map {@code item} entries still load (backward compat for ~9,800
 *       production files);</li>
 *   <li>the new lossless JSON {@code item} form loads;</li>
 *   <li>{@code itemBarter} in the new JSON form loads;</li>
 *   <li>{@link ItemStackUtils} serialize/deserialize round-trip preserves the item.</li>
 * </ul>
 * <p>
 * MockBukkit limit: its {@code serializeItemAsJson}/{@code deserializeItemFromJson}
 * route through the legacy {@code ItemStack.serialize()} map + Gson, so Paper's lossless
 * Adventure component re-emission (flat lore vs empty-text-root + {@code extra}, and
 * {@code custom_data} placement) cannot be proven here. Byte-exact component round-trip
 * requires a real Paper server. These tests therefore assert item type unconditionally
 * (what MockBukkit guarantees) and treat name/lore/custom_data preservation as
 * best-effort, documented here rather than hard-asserted.
 */
@Tag("integration")
class ShopSaveLoadItemRoundTripTest extends BaseMockBukkitTest {

    private static final UUID OWNER_LEGACY = UUID.fromString("12345678-1234-1234-1234-000000000101");
    private static final UUID OWNER_JSON = UUID.fromString("12345678-1234-1234-1234-000000000102");
    private static final UUID OWNER_BARTER_JSON = UUID.fromString("12345678-1234-1234-1234-000000000103");

    @Test
    void legacyYamlMapItemLoadsUnchanged() throws Exception {
        World world = getServer().addSimpleWorld("roundtrip-legacy-world");
        Location location = new Location(world, 4000, 65, 4000);
        placeSignAndChest(world, location, BlockFace.NORTH);

        ItemStack stock = storedFormVoteKey();

        File data = new File(getPlugin().getDataFolder(), "Data");
        assertTrue(data.mkdirs() || data.isDirectory());
        File source = new File(data, OWNER_LEGACY + ".yml");
        YamlConfiguration yaml = new YamlConfiguration();
        String prefix = "shops." + OWNER_LEGACY + ".1.";
        yaml.set(prefix + "location", "roundtrip-legacy-world,4000,65,4000");
        yaml.set(prefix + "facing", "NORTH");
        yaml.set(prefix + "price", 5.0);
        yaml.set(prefix + "amount", 1);
        yaml.set(prefix + "type", "sell");
        yaml.set(prefix + "item", stock);
        yaml.save(source);

        getPlugin().getShopRevancedHandler().loadShops();
        getServer().getScheduler().performTicks(5);

        AbstractShop loaded = getPlugin().getShopRevancedHandler().getShop(location);
        assertNotNull(loaded, "Legacy YAML-map sell shop should still load");
        assertEquals(ShopType.SELL, loaded.getType());
        // MockBukkit's legacy ItemStack.serialize()/deserialize preserves item type but
        // drops Adventure component structure (name/lore/custom_data). On real Paper the
        // legacy map form still loads unchanged via config.getItemStack.
        assertEquals(Material.TRIAL_KEY, loaded.getItemStack().getType());
    }

    @Test
    void jsonFormItemLoads() throws Exception {
        World world = getServer().addSimpleWorld("roundtrip-json-world");
        Location location = new Location(world, 4100, 65, 4100);
        placeSignAndChest(world, location, BlockFace.NORTH);

        ItemStack stock = storedFormVoteKey();
        String json = ItemStackUtils.serializeItemAsJson(stock).toString();

        File data = new File(getPlugin().getDataFolder(), "Data");
        assertTrue(data.mkdirs() || data.isDirectory());
        File source = new File(data, OWNER_JSON + ".yml");
        YamlConfiguration yaml = new YamlConfiguration();
        String prefix = "shops." + OWNER_JSON + ".1.";
        yaml.set(prefix + "location", "roundtrip-json-world,4100,65,4100");
        yaml.set(prefix + "facing", "NORTH");
        yaml.set(prefix + "price", 5.0);
        yaml.set(prefix + "amount", 1);
        yaml.set(prefix + "type", "sell");
        yaml.set(prefix + "item", json);
        yaml.save(source);

        getPlugin().getShopRevancedHandler().loadShops();
        getServer().getScheduler().performTicks(5);

        AbstractShop loaded = getPlugin().getShopRevancedHandler().getShop(location);
        assertNotNull(loaded, "JSON-form sell shop should load");
        assertEquals(ShopType.SELL, loaded.getType());
        assertEquals(Material.TRIAL_KEY, loaded.getItemStack().getType());
        // Name/lore survive JSON round-trip on real Paper (lossless component JSON).
        // MockBukkit drops them via its legacy Gson path — see class-level note.
    }

    @Test
    void jsonFormBarterLoadsPrimaryAndSecondary() throws Exception {
        World world = getServer().addSimpleWorld("roundtrip-barter-json-world");
        Location location = new Location(world, 4200, 65, 4200);
        placeSignAndChest(world, location, BlockFace.NORTH);

        ItemStack stock = storedFormVoteKey();
        ItemStack payment = new ItemStack(Material.EMERALD);
        String stockJson = ItemStackUtils.serializeItemAsJson(stock).toString();
        String paymentJson = ItemStackUtils.serializeItemAsJson(payment).toString();

        File data = new File(getPlugin().getDataFolder(), "Data");
        assertTrue(data.mkdirs() || data.isDirectory());
        File source = new File(data, OWNER_BARTER_JSON + ".yml");
        YamlConfiguration yaml = new YamlConfiguration();
        String prefix = "shops." + OWNER_BARTER_JSON + ".1.";
        yaml.set(prefix + "location", "roundtrip-barter-json-world,4200,65,4200");
        yaml.set(prefix + "facing", "NORTH");
        yaml.set(prefix + "price", 1.0);
        yaml.set(prefix + "amount", 1);
        yaml.set(prefix + "type", "barter");
        yaml.set(prefix + "item", stockJson);
        yaml.set(prefix + "itemBarter", paymentJson);
        yaml.save(source);

        getPlugin().getShopRevancedHandler().loadShops();
        getServer().getScheduler().performTicks(5);

        AbstractShop loaded = getPlugin().getShopRevancedHandler().getShop(location);
        assertNotNull(loaded, "JSON-form barter shop should load");
        assertEquals(ShopType.BARTER, loaded.getType());
        assertEquals(Material.TRIAL_KEY, loaded.getItemStack().getType());
        assertEquals(Material.EMERALD, loaded.getSecondaryItemStack().getType());
    }

    @Test
    void itemStackUtilsJsonRoundTripPreservesType() {
        ItemStack original = storedFormVoteKey();
        ItemStack roundTripped = ItemStackUtils.deserializeItemFromJson(
                ItemStackUtils.serializeItemAsJson(original));

        assertEquals(Material.TRIAL_KEY, roundTripped.getType());
        // Name/lore/custom_data round-trip is a real-Paper property; MockBukkit's legacy
        // Gson path does not preserve them — see class-level note.
    }

    // ---------- fixtures / helpers ----------

    /** VoteKey-like trial key: custom_name + lore as empty-text-root + extra children (D16 stored form). */
    private static ItemStack storedFormVoteKey() {
        ItemStack item = new ItemStack(Material.TRIAL_KEY);
        item.setData(DataComponentTypes.CUSTOM_NAME,
                Component.text("").append(Component.text("Vote Key")));
        item.setData(DataComponentTypes.LORE,
                ItemLore.lore(List.of(Component.text("").append(
                        Component.text("CAN BE REDEEMED AT SPAWN")))));
        return item;
    }

    private static void placeSignAndChest(World world, Location location, BlockFace facing) {
        Block signBlock = world.getBlockAt(location);
        signBlock.setType(Material.OAK_WALL_SIGN);
        WallSign signData = (WallSign) signBlock.getBlockData();
        signData.setFacing(facing);
        world.setBlockData(location, signData);
        signBlock.getRelative(facing.getOppositeFace()).setType(Material.CHEST);
    }
}
