package com.theflood424k.shoprevanced.handler;

import com.theflood424k.shoprevanced.shop.AbstractShop;
import com.theflood424k.shoprevanced.shop.BarterShop;
import com.theflood424k.shoprevanced.shop.ShopType;
import com.theflood424k.shoprevanced.testsupport.BaseMockBukkitTest;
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
import java.util.LinkedHashSet;
import java.util.UUID;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Covers D6: saved shop entries must come back from disk.
 * <p>
 * Barter save/load was already wired (the save side writes {@code itemBarter}/
 * {@code itemBarterHeadOwner} and the loader reads them), so this test locks in
 * the round-trip behavior and adds the missing unknown-type console warning.
 */
@Tag("integration")
class ShopSaveLoadBarterLoadTest extends BaseMockBukkitTest {

    private static final UUID BARTER_OWNER = UUID.fromString("12345678-1234-1234-1234-000000000091");
    private static final UUID UNKNOWN_OWNER = UUID.fromString("12345678-1234-1234-1234-000000000092");

    @Test
    void barterShopLoadsFromDiskWithSecondaryItem() throws Exception {
        World world = getServer().addSimpleWorld("barter-load-world");
        Location location = new Location(world, 3000, 65, 3000);
        placeSignAndChest(world, location, BlockFace.NORTH);

        File data = new File(getPlugin().getDataFolder(), "Data");
        assertTrue(data.mkdirs() || data.isDirectory());
        File source = new File(data, BARTER_OWNER + ".yml");
        YamlConfiguration yaml = new YamlConfiguration();
        String prefix = "shops." + BARTER_OWNER + ".1.";
        yaml.set(prefix + "location", "barter-load-world,3000,65,3000");
        yaml.set(prefix + "facing", "NORTH");
        yaml.set(prefix + "price", 5.0);
        yaml.set(prefix + "amount", 1);
        yaml.set(prefix + "type", "barter");
        yaml.set(prefix + "item", new ItemStack(Material.DIRT));
        yaml.set(prefix + "itemBarter", new ItemStack(Material.DIAMOND));
        yaml.save(source);

        getPlugin().getShopRevancedHandler().loadShops();
        getServer().getScheduler().performTicks(5);

        AbstractShop loaded = getPlugin().getShopRevancedHandler().getShop(location);
        assertNotNull(loaded, "Barter shop should load from disk");
        assertEquals(ShopType.BARTER, loaded.getType());
        assertTrue(loaded instanceof BarterShop);
        assertEquals(Material.DIAMOND, loaded.getSecondaryItemStack().getType());
        assertEquals(Material.DIRT, loaded.getItemStack().getType());
    }

    @Test
    void unknownShopTypeLogsWarningAndLoadsAsGamble() throws Exception {
        World world = getServer().addSimpleWorld("barter-unknown-world");
        Location location = new Location(world, 3100, 65, 3100);
        placeSignAndChest(world, location, BlockFace.NORTH);

        var pluginLogger = getPlugin().getLogger();
        pluginLogger.setLevel(Level.ALL);
        TestLogHandler handler = new TestLogHandler();
        pluginLogger.addHandler(handler);
        try {
            File data = new File(getPlugin().getDataFolder(), "Data");
            assertTrue(data.mkdirs() || data.isDirectory());
            File source = new File(data, UNKNOWN_OWNER + ".yml");
            YamlConfiguration yaml = new YamlConfiguration();
            String prefix = "shops." + UNKNOWN_OWNER + ".1.";
            yaml.set(prefix + "location", "barter-unknown-world,3100,65,3100");
            yaml.set(prefix + "facing", "NORTH");
            yaml.set(prefix + "price", 1.0);
            yaml.set(prefix + "amount", 1);
            yaml.set(prefix + "type", "not-a-real-shop-type");
            yaml.set(prefix + "item", new ItemStack(Material.STONE));
            yaml.save(source);

            getPlugin().getShopRevancedHandler().loadShops();
            getServer().getScheduler().performTicks(5);

            AbstractShop loaded = getPlugin().getShopRevancedHandler().getShop(location);
            assertNotNull(loaded, "Shop with unknown type should still load (as GAMBLE)");
            assertEquals(ShopType.GAMBLE, loaded.getType(), "Unknown type must fall back to GAMBLE");

            boolean warned = handler.records.stream()
                    .anyMatch(r -> r.getLevel() == Level.WARNING
                            && r.getMessage() != null
                            && r.getMessage().contains("unrecognized shop type"));
            assertTrue(warned, "Expected a WARNING about the unrecognized shop type");
        } finally {
            pluginLogger.removeHandler(handler);
        }
    }

    private static void placeSignAndChest(World world, Location location, BlockFace facing) {
        Block signBlock = world.getBlockAt(location);
        signBlock.setType(Material.OAK_WALL_SIGN);
        WallSign signData = (WallSign) signBlock.getBlockData();
        signData.setFacing(facing);
        world.setBlockData(location, signData);
        signBlock.getRelative(facing.getOppositeFace()).setType(Material.CHEST);
    }

    private static final class TestLogHandler extends Handler {
        final LinkedHashSet<LogRecord> records = new LinkedHashSet<>();

        @Override
        public void publish(LogRecord record) {
            records.add(record);
        }

        @Override
        public void flush() {
        }

        @Override
        public void close() {
        }
    }
}
