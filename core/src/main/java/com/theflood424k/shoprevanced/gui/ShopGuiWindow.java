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

/**
 * Base class for a paged chest GUI window: a 54-slot inventory with a nine-slot top menu bar,
 * a nine-slot bottom menu bar, and a 27-slot body that subclasses fill with page content.
 * Tracks the viewing player, the current page index, and an optional previous window for back navigation.
 */
public abstract class ShopGuiWindow {

    /**
     * The three layout regions of a window's inventory: the top and bottom menu bars and the scrollable body between them.
     */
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

    /**
     * Creates an empty window bound to the given player; the inventory itself is built later by the subclass.
     *
     * @param player UUID of the player who will view this window
     */
    public ShopGuiWindow(UUID player){
        this.player = player;
        page = null;
        prevWindow = null;
        currentSlot = 9;
    }

    /**
     * Turns to the next body page when one exists: a next-page icon in the bottom-right slot marks more content.
     * Moves that icon down to the bottom bar, advances the page index, and asks the subclass to re-populate the body.
     *
     * @return {@code true} if the page was turned, or {@code false} if the window has no next page
     */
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

    /**
     * Turns back to the previous body page when one exists: a previous-page icon in the bottom-left slot marks earlier content.
     * Restores the next-page icon to the bottom bar, decrements the page index (clearing the icon again on page 0), and re-populates the body.
     *
     * @return {@code true} if the page was turned, or {@code false} if the window is already on its first page
     */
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

    /**
     * Remembers the window to return to when the player uses the back icon, and places that icon in the first slot.
     *
     * @param prevWindow the window to reopen when navigating back
     */
    public void setPrevWindow(ShopGuiWindow prevWindow){
        this.prevWindow = prevWindow;
        page.setItem(0, this.getBackIcon());
    }

    /**
     * @return {@code true} if a previous window is set, meaning the back icon should return somewhere
     */
    public boolean hasPrevWindow(){
        if(prevWindow == null)
            return false;
        return true;
    }

    //this method will add to the GUI with taking into account top and bottom menu bars
    /**
     * Places an icon in the next free body slot (slots 9-44), so content never overwrites either menu bar.
     *
     * @param icon the item to place in the body
     * @return {@code false} if the body is already full and the icon was not added
     */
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

    /**
     * Opens this window's inventory for its player.
     *
     * @return {@code true} if the inventory was opened, or {@code false} if the player is not online
     */
    public boolean open(){
        Player p = this.getPlayer();
        if(p != null){
            p.openInventory(this.page);
            return true;
        }
        return false;
    }

    //override in subclasses
    /**
     * Populates the body with the content for the current page and resets the insertion cursor to the first body slot.
     * Subclasses override this to lay out their page content.
     */
    protected void initInvContents(){
        currentSlot = 9;
    }

    /**
     * Removes every item from the 27 body slots, leaving both menu bars intact.
     */
    protected void clearInvBody(){
        for(int i=9; i<INV_SIZE-9; i++){
            iconVersions[i]++;
            page.setItem(i, null);
        }
    }

    /**
     * Fills the top menu bar (slots 0-8); subclasses override this to add their controls.
     */
    protected void makeMenuBarUpper(){/* override in subclasses */}
    /**
     * Fills the bottom menu bar (slots 45-53); subclasses override this to add their controls.
     */
    protected void makeMenuBarLower(){/* override in subclasses */}

    /**
     * Resolves the window's owning player UUID to the currently online player.
     *
     * @return the online player, or {@code null} if they have logged off
     */
    public Player getPlayer(){
        return Bukkit.getPlayer(player);
    }

    /**
     * @return the inventory backing this window, or {@code null} before the subclass builds it
     */
    public Inventory getInventory(){
        return this.page;
    }

    /**
     * @return the inventory title shown to the player
     */
    public String getTitle(){
        return this.title;
    }

    /**
     * @return the configured previous-page icon for the bottom bar
     */
    protected ItemStack getPrevPageIcon(){
        return ShopRevanced.getPlugin().getGuiHandler().getIcon(ShopRevancedGuiHandler.GuiIcon.MENUBAR_LAST_PAGE, null, null);
    }

    /**
     * @return the configured next-page icon for the bottom bar
     */
    protected ItemStack getNextPageIcon(){
        return ShopRevanced.getPlugin().getGuiHandler().getIcon(ShopRevancedGuiHandler.GuiIcon.MENUBAR_NEXT_PAGE, null, null);
    }

    /**
     * @return the configured back icon used to return to the previous window
     */
    protected ItemStack getBackIcon(){
        return ShopRevanced.getPlugin().getGuiHandler().getIcon(ShopRevancedGuiHandler.GuiIcon.MENUBAR_BACK, null, null);
    }
}



