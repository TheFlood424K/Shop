package com.theflood424k.shoprevanced.gui;

import com.theflood424k.shoprevanced.ShopRevanced;
import com.theflood424k.shoprevanced.handler.ShopRevancedGuiHandler;
import com.theflood424k.shoprevanced.shop.AbstractShop;
import com.theflood424k.shoprevanced.util.ComparatorShopType;
import org.bukkit.Bukkit;
import org.bukkit.inventory.ItemStack;

import java.util.Collections;
import java.util.List;
import java.util.UUID;

public class ListSearchResultsWindow extends ShopGuiWindow {

    private ItemStack searchItem;

    public ListSearchResultsWindow(UUID player, ItemStack searchItem){
        super(player);

        this.title = ShopRevanced.getPlugin().getGuiHandler().getTitle(ShopRevancedGuiHandler.GuiTitle.LIST_SEARCH_RESULTS);

        this.page = Bukkit.createInventory(null, INV_SIZE, this.title);
        this.searchItem = searchItem;
        initInvContents();
    }

    @Override
    protected void initInvContents() {
        super.initInvContents();
        this.clearInvBody();

        makeMenuBarUpper();
        makeMenuBarLower();

        List<AbstractShop> shops = ShopRevanced.getPlugin().getShopRevancedHandler().getShopsByItem(this.searchItem);
        Collections.sort(shops, new ComparatorShopType());

        int startIndex = pageIndex * 36; //36 items is a full page in the inventory
        ItemStack icon;
        boolean added = true;

        for (int i=startIndex; i< shops.size(); i++) {
            AbstractShop shop = shops.get(i);
            icon = ShopRevanced.getPlugin().getGuiHandler().getIcon(ShopRevancedGuiHandler.GuiIcon.LIST_SHOP, null, shop);

            if(!this.addIcon(icon, shop.getPendingHeadOwner())){
                added = false;
                break;
            }
        }

        if(added){
            page.setItem(53, null);
        }
        else{
            page.setItem(53, this.getNextPageIcon());
        }
    }
}







