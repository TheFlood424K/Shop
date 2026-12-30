package com.theflood424k.shoprevanced.gui;


import com.theflood424k.shoprevanced.ShopRevanced;
import com.theflood424k.shoprevanced.handler.ShopRevancedGuiHandler;
import com.theflood424k.shoprevanced.util.PlayerHeadCache;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.util.UUID;

public abstract class ShopGuiWindow {

    public enum GUIArea{
        TOP_BAR, BOTTOM_BAR, BODY;
    }

    protected int INV_SIZE = 54;
    protected String title;
    protected Inventory page;
    protected ShopGuiWindow prevWindow;
    protected UUID player;
    private int currentSlot;
    private final int[] iconVersions = new int[INV_SIZE];
    protected int pageIndex;

    public ShopGuiWindow(UUID player){
        this.player = player;
        page = null;
        prevWindow = null;
        currentSlot = 9;
    }

    public boolean scrollPageNext(){
        ItemStack nextPageIcon = page.getItem(53);

        if(nextPageIcon != null){
            //set the previous scroll page
            page.setItem(45, this.getPrevPageIcon());

            this.pageIndex++;

            initInvContents();

            return true;
        }
        return false;
    }

    public boolean scrollPagePrev(){
        ItemStack nextPageIcon = page.getItem(45);

        if(nextPageIcon != null){
            //set the next scroll page
            page.setItem(53, this.getNextPageIcon());

            this.pageIndex--;

            if(pageIndex == 0){
                page.setItem(45, null);
            }

            initInvContents();

            return true;
        }
        return false;
    }

    public void setPrevWindow(ShopGuiWindow prevWindow){
        this.prevWindow = prevWindow;
        page.setItem(0, this.getBackIcon());
    }

    public boolean hasPrevWindow(){
        if(prevWindow == null)
            return false;
        return true;
    }

    //this method will add to the GUI with taking into account top and bottom menu bars
    protected boolean addIcon(ItemStack icon){
        return addIcon(icon, null);
    }

    /**
     * Adds an icon and, when necessary, resolves its traded-head owner without blocking the GUI.
     * The completion callback replaces only the same icon generation, leaving replaced or cleared slots alone.
     *
     * @param icon icon to display
     * @param pendingHeadOwner owner stripped from the traded head, or null
     * @return true when the icon was placed
     */
    protected boolean addIcon(ItemStack icon, UUID pendingHeadOwner){

        //this page has been filled with icons
        if(currentSlot == 45)
            return false;

        int iconSlot = currentSlot;
        int iconVersion = ++iconVersions[iconSlot];
        page.setItem(iconSlot, icon);
        currentSlot++;

        if(icon != null && icon.hasItemMeta()) {
            String owner = icon.getItemMeta().getPersistentDataContainer().get(
                    ShopRevanced.getPlugin().getPlayerUUIDNameSpacedKey(), PersistentDataType.STRING);
            if(owner != null) {
                try {
                    ShopRevanced.getPlugin().getGuiHandler().requestPlayerHeadResolution(UUID.fromString(owner));
                } catch (IllegalArgumentException ignored) {
                    // Ignore malformed persistent metadata rather than attempting a profile lookup.
                }
            }
        }

        if(icon != null && pendingHeadOwner != null) {
            ItemStack displayedIcon = icon;
            PlayerHeadCache.requestResolution(pendingHeadOwner, () -> {
                Player viewer = getPlayer();
                if (viewer == null) return;
                ShopRevanced.getPlugin().getFoliaLib().getScheduler().runAtEntity(viewer, task -> {
                    if (iconVersions[iconSlot] != iconVersion || !viewer.isOnline()
                            || !displayedIcon.equals(page.getItem(iconSlot))) return;
                    ItemStack resolvedIcon = displayedIcon.clone();
                    if (PlayerHeadCache.attachCompleteProfile(resolvedIcon, pendingHeadOwner)) {
                        page.setItem(iconSlot, resolvedIcon);
                    }
                });
            });
        }

        return true;
    }

    public boolean open(){
        Player p = this.getPlayer();
        if(p != null){
            p.openInventory(this.page);
            return true;
        }
        return false;
    }

    //override in subclasses
    protected void initInvContents(){
        currentSlot = 9;
    }

    protected void clearInvBody(){
        for(int i=9; i<INV_SIZE-9; i++){
            iconVersions[i]++;
            page.setItem(i, null);
        }
    }

    protected void makeMenuBarUpper(){/* override in subclasses */}
    protected void makeMenuBarLower(){/* override in subclasses */}

    public Player getPlayer(){
        return Bukkit.getPlayer(player);
    }

    public Inventory getInventory(){
        return this.page;
    }

    public String getTitle(){
        return this.title;
    }

    protected ItemStack getPrevPageIcon(){
        return ShopRevanced.getPlugin().getGuiHandler().getIcon(ShopRevancedGuiHandler.GuiIcon.MENUBAR_LAST_PAGE, null, null);
    }

    protected ItemStack getNextPageIcon(){
        return ShopRevanced.getPlugin().getGuiHandler().getIcon(ShopRevancedGuiHandler.GuiIcon.MENUBAR_NEXT_PAGE, null, null);
    }

    protected ItemStack getBackIcon(){
        return ShopRevanced.getPlugin().getGuiHandler().getIcon(ShopRevancedGuiHandler.GuiIcon.MENUBAR_BACK, null, null);
    }
}



