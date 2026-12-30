package com.theflood424k.shoprevanced.shop;

import com.theflood424k.shoprevanced.ShopRevanced;
import com.theflood424k.shoprevanced.listener.DisplayListener;
import com.theflood424k.shoprevanced.testsupport.BaseMockBukkitTest;
import com.theflood424k.shoprevanced.testsupport.TestReflection;
import com.theflood424k.shoprevanced.util.CurrencyType;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.type.WallSign;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockbukkit.mockbukkit.world.WorldMock;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import org.mockito.MockedStatic;
import org.mockito.Mockito;

/**
 * Direct unit tests for shop money-math: pricing, balances, and economy rounding.
 * <p>
 * These tests extend {@link BaseMockBukkitTest} and cover:
 * <ul>
 *   <li>{@link AbstractShop#create} factory for each {@link ShopType}</li>
 *   <li>Price/amount getter/setter round-trips</li>
 *   <li>{@link AbstractShop#getPricePerItem()} and {@link AbstractShop#getItemsPerPriceUnit()}</li>
 *   <li>{@link AbstractShop#getStock()} for admin vs non-admin shops</li>
 *   <li>{@link BuyShop#calculateStock()} with ITEM currency (sufficient/zero/zero-price/partial)</li>
 *   <li>{@link ComboShop#getPriceBuy()}/{@link ComboShop#getPriceSell()}</li>
 *   <li>{@link BarterShop#isInitialized()}</li>
 *   <li>{@link GambleShop#isAdmin()} and {@link GambleShop#getStock()}</li>
 *   <li>Economy rounding (no NaN/Infinity)</li>
 * </ul>
 */
class ShopMoneyMathTest extends BaseMockBukkitTest {

    private WorldMock world;
    private PlayerMock owner;
    private Location signLoc;
    private Location chestLoc;

    @BeforeEach
    void setUpWorld() {
        world = addSimpleWorldPatched("world");
        owner = getServer().addPlayer();

        // Place a wall sign with a chest behind it (NORTH-facing sign, chest to the SOUTH)
        signLoc = new Location(world, 20, 65, 20);
        Block signBlock = world.getBlockAt(signLoc);
        signBlock.setType(Material.OAK_WALL_SIGN);
        WallSign wallSign = (WallSign) signBlock.getBlockData();
        wallSign.setFacing(BlockFace.NORTH);
        world.setBlockData(signLoc, wallSign);

        chestLoc = signBlock.getRelative(BlockFace.NORTH.getOppositeFace()).getLocation();
        Block chestBlock = world.getBlockAt(chestLoc);
        chestBlock.setType(Material.CHEST);

        // Default config: ITEM currency with emerald, no partial sales
        setConfig("currencyType", CurrencyType.ITEM);
        setConfig("itemCurrency", new ItemStack(Material.EMERALD));
        setConfig("allowPartialSales", false);
    }

    // ------------------------------------------------------------------
    // 1. AbstractShop.create() factory
    // ------------------------------------------------------------------

    @DisplayName("AbstractShop.create: SELL returns SellShop")
    @Test
    void create_sellType_returnsSellShop() {
        AbstractShop shop = AbstractShop.create(signLoc, owner.getUniqueId(), 10.0, 0.0, 1, false, ShopType.SELL, BlockFace.NORTH);
        assertInstanceOf(SellShop.class, shop);
        assertEquals(ShopType.SELL, shop.getType());
    }

    @DisplayName("AbstractShop.create: BUY returns BuyShop")
    @Test
    void create_buyType_returnsBuyShop() {
        AbstractShop shop = AbstractShop.create(signLoc, owner.getUniqueId(), 10.0, 0.0, 1, false, ShopType.BUY, BlockFace.NORTH);
        assertInstanceOf(BuyShop.class, shop);
        assertEquals(ShopType.BUY, shop.getType());
    }

    @DisplayName("AbstractShop.create: BARTER returns BarterShop")
    @Test
    void create_barterType_returnsBarterShop() {
        AbstractShop shop = AbstractShop.create(signLoc, owner.getUniqueId(), 10.0, 0.0, 1, false, ShopType.BARTER, BlockFace.NORTH);
        assertInstanceOf(BarterShop.class, shop);
        assertEquals(ShopType.BARTER, shop.getType());
    }

    @DisplayName("AbstractShop.create: GAMBLE returns GambleShop")
    @Test
    void create_gambleType_returnsGambleShop() {
        try (MockedStatic<ShopRevanced> mocked = mockStaticWithGambleListener()) {
            AbstractShop shop = AbstractShop.create(signLoc, owner.getUniqueId(), 10.0, 0.0, 1, false, ShopType.GAMBLE, BlockFace.NORTH);
            assertInstanceOf(GambleShop.class, shop);
            assertEquals(ShopType.GAMBLE, shop.getType());
        }
    }

    @DisplayName("AbstractShop.create: COMBO returns ComboShop")
    @Test
    void create_comboType_returnsComboShop() {
        AbstractShop shop = AbstractShop.create(signLoc, owner.getUniqueId(), 10.0, 5.0, 1, false, ShopType.COMBO, BlockFace.NORTH);
        assertInstanceOf(ComboShop.class, shop);
        assertEquals(ShopType.COMBO, shop.getType());
    }

    // ------------------------------------------------------------------
    // 2. getPrice()/setPrice() round-trip
    // ------------------------------------------------------------------

    @DisplayName("getPrice/setPrice: round-trip preserves value")
    @Test
    void priceGetterSetter_roundTrip() {
        AbstractShop shop = AbstractShop.create(signLoc, owner.getUniqueId(), 42.5, 0.0, 1, false, ShopType.SELL, BlockFace.NORTH);
        assertEquals(42.5, shop.getPrice());

        shop.setPrice(99.25);
        assertEquals(99.25, shop.getPrice());
    }

    // ------------------------------------------------------------------
    // 3. getAmount()/setAmount() round-trip
    // ------------------------------------------------------------------

    @DisplayName("getAmount/setAmount: round-trip preserves value")
    @Test
    void amountGetterSetter_roundTrip() {
        AbstractShop shop = AbstractShop.create(signLoc, owner.getUniqueId(), 10.0, 0.0, 7, false, ShopType.SELL, BlockFace.NORTH);
        assertEquals(7, shop.getAmount());

        shop.setAmount(3);
        assertEquals(3, shop.getAmount());
    }

    // ------------------------------------------------------------------
    // 4. getPricePerItem() = price / amount
    // ------------------------------------------------------------------

    @DisplayName("getPricePerItem: price=10, amount=2 -> 5.0")
    @Test
    void pricePerItem_tenDividedByTwo_isFive() {
        AbstractShop shop = AbstractShop.create(signLoc, owner.getUniqueId(), 10.0, 0.0, 2, false, ShopType.SELL, BlockFace.NORTH);
        assertEquals(5.0, shop.getPricePerItem());
    }

    @DisplayName("getPricePerItem: price=1, amount=3 -> 0.333...")
    @Test
    void pricePerItem_oneDividedByThree_isOneThird() {
        AbstractShop shop = AbstractShop.create(signLoc, owner.getUniqueId(), 1.0, 0.0, 3, false, ShopType.SELL, BlockFace.NORTH);
        assertEquals(1.0 / 3.0, shop.getPricePerItem());
    }

    // ------------------------------------------------------------------
    // 5. getItemsPerPriceUnit() = amount / price
    // ------------------------------------------------------------------

    @DisplayName("getItemsPerPriceUnit: amount=10, price=2 -> 5.0")
    @Test
    void itemsPerPriceUnit_tenDividedByTwo_isFive() {
        AbstractShop shop = AbstractShop.create(signLoc, owner.getUniqueId(), 2.0, 0.0, 10, false, ShopType.SELL, BlockFace.NORTH);
        assertEquals(5.0, shop.getItemsPerPriceUnit());
    }

    @DisplayName("getItemsPerPriceUnit: amount=3, price=1 -> 3.0")
    @Test
    void itemsPerPriceUnit_threeDividedByOne_isThree() {
        AbstractShop shop = AbstractShop.create(signLoc, owner.getUniqueId(), 1.0, 0.0, 3, false, ShopType.SELL, BlockFace.NORTH);
        assertEquals(3.0, shop.getItemsPerPriceUnit());
    }

    // ------------------------------------------------------------------
    // 6. getStock(): admin -> MAX_VALUE, non-admin -> 0 when no inventory
    // ------------------------------------------------------------------

    @DisplayName("getStock: admin shop returns Integer.MAX_VALUE")
    @Test
    void stock_adminShop_returnsMaxValue() {
        AbstractShop shop = AbstractShop.create(signLoc, owner.getUniqueId(), 10.0, 0.0, 1, true, ShopType.SELL, BlockFace.NORTH);
        assertEquals(Integer.MAX_VALUE, shop.getStock());
    }

    @DisplayName("getStock: non-admin shop without chest returns 0")
    @Test
    void stock_nonAdminNoChest_returnsZero() {
        AbstractShop shop = AbstractShop.create(signLoc, owner.getUniqueId(), 10.0, 0.0, 1, false, ShopType.SELL, BlockFace.NORTH);
        assertEquals(0, shop.getStock());
    }

    // ------------------------------------------------------------------
    // 7. BuyShop.calculateStock() with ITEM currency
    // ------------------------------------------------------------------

    @DisplayName("BuyShop.calculateStock: sufficient funds -> stock = funds / price (floor)")
    @Test
    void buyShop_sufficientFunds_stockIsFloorOfFundsDividedByPrice() {
        // Create shop, wire up chest location via reflection, stock emeralds in chest
        BuyShop shop = (BuyShop) AbstractShop.create(signLoc, owner.getUniqueId(), 10.0, 0.0, 1, false, ShopType.BUY, BlockFace.NORTH);
        TestReflection.setField(shop, "chestLocation", chestLoc);

        InventoryHolder holder = (InventoryHolder) world.getBlockAt(chestLoc).getState();
        holder.getInventory().addItem(new ItemStack(Material.EMERALD, 64));

        shop.updateStock();
        assertEquals(6, shop.getStock(), "64 emeralds / price 10 = 6 (floor)");
    }

    @DisplayName("BuyShop.calculateStock: zero funds -> stock = 0")
    @Test
    void buyShop_zeroFunds_stockIsZero() {
        BuyShop shop = (BuyShop) AbstractShop.create(signLoc, owner.getUniqueId(), 10.0, 0.0, 1, false, ShopType.BUY, BlockFace.NORTH);
        TestReflection.setField(shop, "chestLocation", chestLoc);

        // Chest is empty -> funds = 0
        shop.updateStock();
        assertEquals(0, shop.getStock());
    }

    @DisplayName("BuyShop.calculateStock: price == 0 -> Integer.MAX_VALUE")
    @Test
    void buyShop_priceZero_stockIsMaxValue() {
        BuyShop shop = (BuyShop) AbstractShop.create(signLoc, owner.getUniqueId(), 0.0, 0.0, 1, false, ShopType.BUY, BlockFace.NORTH);
        TestReflection.setField(shop, "chestLocation", chestLoc);

        InventoryHolder holder = (InventoryHolder) world.getBlockAt(chestLoc).getState();
        holder.getInventory().addItem(new ItemStack(Material.EMERALD, 64));

        shop.updateStock();
        assertEquals(Integer.MAX_VALUE, shop.getStock());
    }

    @DisplayName("BuyShop.calculateStock: partial sales enabled, insufficient for full but enough for one item")
    @Test
    void buyShop_partialSales_enabled_insufficientForFull_stockIsOne() {
        setConfig("allowPartialSales", true);

        // price=10, amount=2 -> pricePerItem=5. Funds=5 -> floor(5/10)=0, but 5 >= 5 -> stock=1
        BuyShop shop = (BuyShop) AbstractShop.create(signLoc, owner.getUniqueId(), 10.0, 0.0, 2, false, ShopType.BUY, BlockFace.NORTH);
        shop.setItemStack(new ItemStack(Material.DIRT));
        TestReflection.setField(shop, "chestLocation", chestLoc);

        InventoryHolder holder = (InventoryHolder) world.getBlockAt(chestLoc).getState();
        holder.getInventory().addItem(new ItemStack(Material.EMERALD, 5));

        shop.updateStock();
        assertEquals(1, shop.getStock());
    }

    // ------------------------------------------------------------------
    // 8. ComboShop.getPriceBuy()/getPriceSell()
    // ------------------------------------------------------------------

    @DisplayName("ComboShop.getPriceBuy returns buy price, getPriceSell returns sell price")
    @Test
    void comboShop_buyAndSellPrices_areSeparate() {
        ComboShop shop = (ComboShop) AbstractShop.create(signLoc, owner.getUniqueId(), 10.0, 5.0, 1, false, ShopType.COMBO, BlockFace.NORTH);
        assertEquals(10.0, shop.getPriceBuy());
        assertEquals(5.0, shop.getPriceSell());
        // getPrice() (inherited) returns the buy price for ComboShop
        assertEquals(10.0, shop.getPrice());
    }

    // ------------------------------------------------------------------
    // 9. BarterShop.isInitialized()
    // ------------------------------------------------------------------

    @DisplayName("BarterShop.isInitialized: false with only item, true with item + secondaryItem")
    @Test
    void barterShop_isInitialized_requiresBothItems() {
        BarterShop shop = (BarterShop) AbstractShop.create(signLoc, owner.getUniqueId(), 10.0, 0.0, 1, false, ShopType.BARTER, BlockFace.NORTH);

        // No items set at all
        assertFalse(shop.isInitialized());

        // Only primary item
        shop.setItemStack(new ItemStack(Material.DIRT));
        assertFalse(shop.isInitialized(), "Primary item alone should not initialize a barter shop");

        // Primary + secondary item
        shop.setSecondaryItemStack(new ItemStack(Material.EMERALD));
        assertTrue(shop.isInitialized(), "Primary + secondary item should initialize a barter shop");
    }

    // ------------------------------------------------------------------
    // 10. GambleShop.isAdmin() always true, getStock() MAX_VALUE
    // ------------------------------------------------------------------

    @DisplayName("GambleShop.isAdmin: always true")
    @Test
    void gambleShop_isAdmin_alwaysTrue() {
        try (MockedStatic<ShopRevanced> mocked = mockStaticWithGambleListener()) {
            GambleShop shop = (GambleShop) AbstractShop.create(signLoc, owner.getUniqueId(), 10.0, 0.0, 1, false, ShopType.GAMBLE, BlockFace.NORTH);
            assertTrue(shop.isAdmin());
        }
    }

    @DisplayName("GambleShop.getStock: returns Integer.MAX_VALUE")
    @Test
    void gambleShop_getStock_returnsMaxValue() {
        try (MockedStatic<ShopRevanced> mocked = mockStaticWithGambleListener()) {
            GambleShop shop = (GambleShop) AbstractShop.create(signLoc, owner.getUniqueId(), 10.0, 0.0, 1, false, ShopType.GAMBLE, BlockFace.NORTH);
            assertEquals(Integer.MAX_VALUE, shop.getStock());
        }
    }

    // ------------------------------------------------------------------
    // 11. Economy rounding: no NaN/Infinity
    // ------------------------------------------------------------------

    @DisplayName("getPricePerItem: price=7, amount=3 -> 2.333..., not NaN or Infinity")
    @Test
    void pricePerItem_sevenDividedByThree_noNaNOrInfinity() {
        AbstractShop shop = AbstractShop.create(signLoc, owner.getUniqueId(), 7.0, 0.0, 3, false, ShopType.SELL, BlockFace.NORTH);
        double ppi = shop.getPricePerItem();
        assertEquals(7.0 / 3.0, ppi);
        assertFalse(Double.isNaN(ppi), "pricePerItem must not be NaN");
        assertFalse(Double.isInfinite(ppi), "pricePerItem must not be Infinite");
        assertTrue(ppi > 2.0 && ppi < 3.0, "pricePerItem should be between 2 and 3");
    }

    // ------------------------------------------------------------------
    // Helper: mock ShopRevanced.getPlugin().getDisplayListener().getRandomItem()
    // ------------------------------------------------------------------

    private MockedStatic<ShopRevanced> mockStaticWithGambleListener() {
        ShopRevanced realPlugin = getPlugin();
        ShopRevanced spyPlugin = Mockito.spy(realPlugin);
        DisplayListener mockListener = Mockito.mock(DisplayListener.class);
        when(mockListener.getRandomItem(any(AbstractShop.class))).thenReturn(new ItemStack(Material.DIRT));
        when(spyPlugin.getDisplayListener()).thenReturn(mockListener);

        MockedStatic<ShopRevanced> mocked = Mockito.mockStatic(ShopRevanced.class);
        mocked.when(() -> ShopRevanced.getPlugin()).thenReturn(spyPlugin);
        return mocked;
    }
}
