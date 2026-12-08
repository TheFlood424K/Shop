package com.theflood424k.shoprevanced.util;

import io.papermc.paper.registry.RegistryKey;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TranslatableComponent;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import com.theflood424k.shoprevanced.ShopRevanced;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Directional;
import org.bukkit.block.data.type.WallSign;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.ArmorMeta;
import org.bukkit.inventory.meta.MusicInstrumentMeta;
import org.bukkit.inventory.meta.trim.TrimMaterial;
import org.bukkit.inventory.meta.trim.TrimPattern;
import org.bukkit.util.EulerAngle;
import org.bukkit.util.Vector;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.inventory.meta.FireworkMeta;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.block.Sign;
import org.bukkit.configuration.file.YamlConfiguration;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.DecimalFormat;
import java.util.*;
import java.util.logging.Level;

import java.io.ByteArrayOutputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Static helper utilities for the plugin: sign and number formatting, string and color-code
 * handling, location and chunk keys, item display text, version checks, and file plus Base64
 * ItemStack serialization helpers.
 */
public class UtilMethods {

    private static ArrayList<Material> nonIntrusiveMaterials = new ArrayList<Material>();

    /**
     * Trims text so it fits on a single sign line: characters are dropped once their cumulative
     * width in the Minecraft font would exceed the sign's line budget, while color codes are kept
     * because they add no width.
     *
     * @param text the raw text to trim
     * @return the longest prefix of the text that fits one sign line
     */
    public static String trimForSign(String text) {
        final int MAX_SIGN_WIDTH = 80; // Maximum width allowed on a sign line
        int currentWidth = 0;
        StringBuilder result = new StringBuilder();
        
        // Process each character
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            
            // Handle color codes (they don't take up width)
            if ((c == '§' || c == '&') && i + 1 < text.length()) {
                char nextChar = text.charAt(i + 1);
                if ("0123456789abcdefklmnorxABCDEFKLMNORX".indexOf(nextChar) != -1) {
                    result.append(c).append(nextChar);
                    i++; // Skip the next character (color code)
                    continue;
                }
            }
            
            // Get the width of the current character
            int charWidth = getMinecraftCharWidth(c);
            
            // Check if adding this character would exceed the width
            if (currentWidth + charWidth >= MAX_SIGN_WIDTH) {
                break; // We've reached the maximum width for the sign
            }
            
            // Add the character and update the width
            result.append(c);
            currentWidth += charWidth;
        }
        
        return result.toString();
    }

    /**
     * Returns the width of a character in the Minecraft font.
     * Based on the width data from Minecraft's font.
     * From: https://bukkit.org/threads/formatting-plugin-output-text-into-columns.8481/#post-133295
     */
    private static int getMinecraftCharWidth(char c) {
        switch (c) {
            // Narrow characters (width = 2)
            case '!': case ',': case '.': case ':': case ';': case 'i': case '|': case '¡':
                return 3;
                // return 2; // For some reason, this width of 2 is not working as expected!
            
            // Width = 3
            case '\'': case 'l': case 'ì': case 'í':
                return 3;
            
            // Width = 4
            case ' ': case 'I': case '[': case ']': case 'ï': case '×':
                return 4;
            
            // Width = 5
            case '"': case '(': case ')': case '<': case '>': case 'f': case 'k': case '{': case '}':
                return 5;
            
            // Width = 7
            case '@': case '~': case '®':
                return 7;
            
            // All other characters (width = 6)
            default:
                return 6;
        }
    }

    //this is used for formatting numbers like 5000 to 5k
    /**
     * Formats a value using the configured price suffixes, e.g. {@code 5000} becomes {@code 5k}.
     * Values below 1000 (or below the configured suffix threshold) fall back to plain decimal
     * formatting.
     *
     * @param value the number to format
     * @param formatZeros accepted for call-site compatibility; it does not change the current
     *        output
     * @return the formatted price string with a suffix when one applies
     */
    public static String formatLongToKString(double value, boolean formatZeros) {
        //Long.MIN_VALUE == -Long.MIN_VALUE so we need an adjustment here
        if (value == Double.MIN_VALUE) return formatLongToKString(Double.MIN_VALUE + 1, formatZeros);
        if (value < 0) return "-" + formatLongToKString(-value, formatZeros);

        Map.Entry<Double, String> e = ShopRevanced.getPlugin().getPriceSuffixes().floorEntry(value);
        Double minimumValue = ShopRevanced.getPlugin().getPriceSuffixMinimumValue();;

        if (value < 1000 || e == null || value < minimumValue){
            if(isDecimal(value))
                /** Sub-threshold values with a fraction keep two forced decimals. */
                return new DecimalFormat("0.00").format(value);
            else
                /** Whole sub-threshold values drop trailing decimals. */
                return new DecimalFormat("#.##").format(value);
        }

        Double divideBy = e.getKey();
        String suffix = e.getValue();

        double truncated = value / (divideBy / 10); //the number part of the output times 10
        boolean hasDecimal = truncated < 100 && (truncated / 10d) != (truncated / 10);

        String builtString = "";
        double fPrice;
        if(hasDecimal){
            fPrice = (truncated / 10d);
        }
        else{
            fPrice = (truncated / 10);
        }

        builtString = new DecimalFormat("#.##").format(fPrice);
        builtString += suffix;
        return builtString;
    }

    /**
     * Checks whether a value has a fractional part.
     *
     * @param d the value to test
     * @return true if the value is not a whole number
     */
    public static boolean isDecimal(double d){
        return (d % 1 != 0);
    }

    /**
     * Checks whether a string parses as a double.
     *
     * @param s the string to test
     * @return true if the string is a valid double, false when parsing fails
     */
    public static boolean isNumber(String s) {
        try {
            Double.parseDouble(s);
        } catch (NumberFormatException e) {
            return false;
        }
        return true;
    }

    /**
     * Checks whether a string parses as a 32-bit integer.
     *
     * @param s the string to test
     * @return true if the string is a valid int, false when parsing fails
     */
    public static boolean isInteger(String s) {
        try {
            Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return false;
        }
        return true;
    }

    /**
     * Checks whether a string parses as a double; behaviorally identical to {@link #isNumber}.
     *
     * @param s the string to test
     * @return true if the string is a valid double, false when parsing fails
     */
    public static boolean isDouble(String s) {
        try {
            Double.parseDouble(s);
        } catch (NumberFormatException e) {
            return false;
        }
        return true;
    }

    /**
     * Converts a yaw angle to the nearest cardinal facing.
     *
     * @param yaw the yaw in degrees
     * @return the cardinal BlockFace the yaw points at
     */
    public static BlockFace yawToFace(float yaw) {
        final BlockFace[] axis = {BlockFace.SOUTH, BlockFace.WEST, BlockFace.NORTH, BlockFace.EAST};
        return axis[Math.round(yaw / 90f) & 0x3];
    }

    /**
     * Converts a horizontal BlockFace to its yaw in degrees; non-horizontal faces fall back to
     * north (180).
     *
     * @param bf the facing to convert
     * @return the yaw in degrees for that facing
     */
    public static float faceToYaw(BlockFace bf) {
        switch(bf){
            case NORTH:
                return 180;
            case NORTH_EAST:
                return 225;
            case EAST:
                return 270;
            case SOUTH_EAST:
                return 315;
            case SOUTH:
                return 0;
            case SOUTH_WEST:
                return 45;
            case WEST:
                return 90;
            case NORTH_WEST:
                return 135;
        }
        return 180;
    }

    /**
     * Capitalizes the first letter of every space-separated word (single-letter words are
     * uppercased entirely).
     *
     * @param line the text to capitalize
     * @return the text with each word starting uppercase
     */
    public static String capitalize(String line) {
        String[] spaces = line.split("\\s+");
        String capped = "";
        for (String s : spaces) {
            if (s.length() > 1)
                capped = capped + Character.toUpperCase(s.charAt(0)) + s.substring(1) + " ";
            else {
                capped = capped + s.toUpperCase() + " ";
            }
        }
        return capped.substring(0, capped.length()-1);
    }

    /**
     * Builds a readable "(x, y, z)" string for a location, optionally prefixed with the world
     * name; returns an empty string for a null location.
     *
     * @param loc the location to describe
     * @param includeWorld whether to prefix the world name
     * @return the readable location text
     */
    public static String getCleanLocation(Location loc, boolean includeWorld){
        String text = "";
        if (loc == null) { return text; }
        if(includeWorld && loc.getWorld() != null)
            text = loc.getWorld().getName() + " - ";
        text = text + "("+ loc.getBlockX() + ", "+loc.getBlockY() + ", "+loc.getBlockZ() + ")";
        return text;
    }

    /**
     * Parses text produced by {@link #getCleanLocation(Location, boolean)} back into a Location,
     * resolving the world from the prefix or defaulting to the "world" world; returns null when
     * the text cannot be parsed.
     *
     * @param cleanLocation the formatted location text
     * @return the parsed Location, or null if parsing fails
     */
    public static Location getLocation(String cleanLocation){
        World world = null;

        if(cleanLocation.contains(" - ")) {
            int dashIndex = cleanLocation.indexOf(" - ");
            world = Bukkit.getWorld(cleanLocation.substring(0, dashIndex));
            cleanLocation = cleanLocation.substring(dashIndex+1, cleanLocation.length());
        }
        else {
            world = Bukkit.getWorld("world");
        }
        cleanLocation = cleanLocation.replaceAll("[^\\d-]", " ");

        String[] sp = cleanLocation.split("\\s+");

        try {
            /** Coordinates are rebuilt as block coordinates in the resolved world. */
            return new Location(world, Integer.valueOf(sp[1]), Integer.valueOf(sp[2]), Integer.valueOf(sp[3]));
        } catch (Exception e){
            return null;
        }
    }

    /**
     * Checks if a chunk is loaded
     * 
     * @param location The location to check
     * @return True if the chunk is loaded, false otherwise
     * 
     * Note: This method should be used instead of `location.getChunk().isChunkLoaded()` 
     * because calling `location.getChunk()` will force a chunk load, which defeats 
     * the purpose of checking if the chunk is already loaded.
     */
    public static boolean isChunkLoaded(Location location) {
        if (location == null || location.getWorld() == null) { return false; }
        return location.getWorld().isChunkLoaded(UtilMethods.floor(location.getBlockX()) >> 4, UtilMethods.floor(location.getBlockZ()) >> 4);
    }
    /**
     * Converts a block X coordinate to chunk space.
     *
     * @param location the location to convert
     * @return the X index of the chunk containing the location
     */
    public static int getChunkX(Location location){ return UtilMethods.floor(location.getBlockX()) >> 4; }
    /**
     * Converts a block Z coordinate to chunk space.
     *
     * @param location the location to convert
     * @return the Z index of the chunk containing the location
     */
    public static int getChunkZ(Location location){ return UtilMethods.floor(location.getBlockZ()) >> 4; }
    /**
     * Checks whether a location falls inside the given chunk (same world and chunk coordinates).
     *
     * @param location the location to test
     * @param chunk the chunk to compare against
     * @return true if the location is inside the chunk
     */
    public static boolean isInChunk(Location location, Chunk chunk){
        if (location == null || location.getWorld() == null || chunk == null) { return false; }
        if (!chunk.getWorld().toString().equals(location.getWorld().toString())) { return false; }
        return chunk.getX() == getChunkX(location) && chunk.getZ() == getChunkZ(location);
    }
    /**
     * Chunk keys are used to identify chunks in the ShopRevanced handler inside of Maps/sets
     * these helpers are used to create and get chunk keys from locations and chunks
     * and help with consistency across the codebase.
     */
    public static String getChunkKey(Location location){
        int chunkX = getChunkX(location);
        int chunkZ = getChunkZ(location);
        String worldName = location.getWorld() != null ? location.getWorld().getName() : "unknown_world";
        /** Joins the world name and chunk coordinates into the shared key format. */
        return createChunkKey(worldName, chunkX, chunkZ);
    }
    /**
     * Builds the chunk key for the chunk's own world and coordinates.
     *
     * @param chunk the chunk to key
     * @return the shared chunk key string
     */
    public static String getChunkKey(Chunk chunk){
        /** Same key format, derived directly from the chunk. */
        return createChunkKey(chunk.getWorld().getName(), chunk.getX(), chunk.getZ());
    }
    /**
     * Joins a world name and chunk coordinates into the "world_chunkX_chunkZ" key used by the
     * plugin's chunk-keyed maps and sets.
     *
     * @param worldName the world name
     * @param chunkX the chunk X coordinate
     * @param chunkZ the chunk Z coordinate
     * @return the combined chunk key
     */
    public static String createChunkKey(String worldName, int chunkX, int chunkZ) {
        return worldName + "_" + chunkX + "_" + chunkZ;
    }
    
    // todo: dig deeper into why we need to use this method
    /**
     * Floors a double to an int, handling negative values correctly (plain casting truncates
     * toward zero); used for block and chunk coordinate math.
     *
     * @param num the value to floor
     * @return the largest int less than or equal to the value
     */
    public static int floor(double num) {
        int floor = (int) num;
        return floor == num ? floor : floor - (int) (Double.doubleToRawLongBits(num) >>> 63);
    }

    /**
     * Builds a debug string of the form "EulerAngle(x, y, z)" for an armor-stand pose angle.
     *
     * @param angle the angle to describe
     * @return the readable angle string
     */
    public static String getEulerAngleString(EulerAngle angle){
        return "EulerAngle("+angle.getX() + ", " + angle.getY() + ", " + angle.getZ() + ")";
    }

    // Returns whether or not a player clicked the left or right side of a wall sign
    // 1 - LEFT SIDE
    // -1 - RIGHT SIDE
    // 0 - EXACT CENTER
    /**
     * Works out which half of a wall sign the player is interacting with, from the vector between
     * the sign's attached block and the player's eyes crossed with their look direction.
     *
     * @param player the interacting player
     * @param signBlock the sign block that was clicked
     * @return 1 for the left half, -1 for the right half, 0 for center or a non-wall sign
     */
    public static int calculateSideFromClickedSign(Player player, Block signBlock){
        if(!(signBlock.getBlockData() instanceof WallSign))
            return 0;
        WallSign s = (WallSign)signBlock.getBlockData();
        BlockFace attachedFace = s.getFacing().getOppositeFace();
        Location chest = signBlock.getRelative(attachedFace).getLocation().add(0.5,0.5,0.5);
        Location head = player.getLocation().add(0, player.getEyeHeight(), 0);

        Vector direction = head.subtract(chest).toVector().normalize();
        Vector look = player.getLocation().getDirection().normalize();

        Vector cp = direction.crossProduct(look);

        double d = 0;
        switch(attachedFace){
            case NORTH:
                d = cp.getZ();
                break;
            case SOUTH:
                d = cp.getZ() * -1;
                break;
            case EAST:
                d = cp.getX() * -1;
                break;
            case WEST:
                d = cp.getX();
                break;
            default:
                break;
        }

        if(player.getLocation().getPitch() < 0)
            d = -d;

        if(d > 0)
            return 1;
        else if(d < 0)
            return -1;
        else
            return 0;
    }

    /**
     * Converts a tick duration into an "M:SS" display string (20 ticks per second); durations of
     * a minute or more are truncated to whole minutes.
     *
     * @param duration the duration in ticks
     * @return the formatted "M:SS" string
     */
    public static String convertDurationToString(int duration) {
        duration = duration / 20;
        if (duration < 10)
            return "0:0" + duration;
        else if (duration < 60)
            return "0:" + duration;
        double mins = duration / 60;
        double secs = (mins - (int) mins);
        secs = (double) Math.round(secs * 100000) / 100000; //round to 2 decimal places
        if (secs == 0)
            return (int) mins + ":00";
        else if (secs < 10)
            return (int) mins + ":0" + (int) secs;
        else
            return (int) mins + ":" + (int) secs;
    }

    /**
     * Offsets a location along the given cardinal direction's axis (north and south move on Z,
     * east and west on X), with per-direction compensation for display-entity centering.
     *
     * @param location the location to shift
     * @param direction the cardinal direction to move toward
     * @param add the distance to move
     * @return the shifted location
     */
    public static Location pushLocationInDirection(Location location, BlockFace direction, double add){
        switch (direction){
            case NORTH:
                location = location.add(-add, 0, -add); //subtract x as a hack for display tags being shifted
            case EAST:
                location = location.add(add, 0, -add); //subtract z as a hack for display tags being shifted
            case SOUTH:
                location = location.add(add, 0, add);  //add to x as a hack for display tags being shifted
            case WEST:
                location = location.add(-add, 0, 0);
        }
        return location;
    }

    /**
     * Computes an item's remaining durability as a percentage.
     *
     * @param item the item to inspect
     * @return the remaining durability from 0 to 100, or 100 for items without durability
     */
    public static int getDurabilityPercent(ItemStack item) {
        if (item.getType().getMaxDurability() > 0) {
            double dur = ((double)(item.getType().getMaxDurability() - item.getDurability()) / (double)item.getType().getMaxDurability());
            return (int)(dur * 100);
        }
        return 100;
    }

    /**
     * Returns an item's display name if it has one, otherwise the capitalized material name
     * (underscores replaced with spaces).
     *
     * @param is the item to name
     * @return the display name or the fallback material name
     */
    public static String getItemName(ItemStack is){
        ItemMeta itemMeta = is.getItemMeta();

        if (itemMeta.getDisplayName() == null || itemMeta.getDisplayName().isEmpty())
            /** Material enum names become readable words for the fallback name. */
            return capitalize(is.getType().name().replace("_", " ").toLowerCase());
        else
            return itemMeta.getDisplayName();
    }

    /**
     * Checks whether a string begins with a parseable UUID.
     *
     * @param name the string to test
     * @return true if the first 36 characters form a UUID
     */
    public static boolean stringStartsWithUUID(String name){
        if (name != null && name.length() > 35){
            try {
                if (UUID.fromString(name.substring(0, 36)) != null)
                    return true;
            } catch (Exception ex) {
                return false;
            }
        }
        return false;
    }

    /**
     * Checks whether a string looks like a serialized "***{x, y, z}" location placeholder, i.e.
     * it starts with the marker, holds at least two commas, and closes with a brace.
     *
     * @param s the string to test
     * @return true if the string embeds a location placeholder
     */
    public static boolean containsLocation(String s){
        if(s == null)
            return false;
        if(s.startsWith("***{")){
            if((s.indexOf(',') != s.lastIndexOf(',')) && s.indexOf('}') != -1)
                return true;
        }
        return false;
    }

    /**
     * Checks whether two locations refer to the same block position (block coordinates only,
     * ignoring world, yaw, and pitch).
     *
     * @param loc1 the first location
     * @param loc2 the second location
     * @return true if both share the same block X, Y, and Z
     */
    public static boolean basicLocationMatch(Location loc1, Location loc2){
        return (loc1.getBlockX() == loc2.getBlockX() && loc1.getBlockY() == loc2.getBlockY() && loc1.getBlockZ() == loc2.getBlockZ());
    }

    /**
     * Checks whether a material can sit around a shop without interfering with it: non-solid
     * blocks plus wall signs and the light block, excluding liquids, fire, portals, and heads.
     * The material list is initialized on first use.
     *
     * @param material the material to test
     * @return true if the material is non-intrusive
     */
    public static boolean materialIsNonIntrusive(Material material){
        if(nonIntrusiveMaterials.isEmpty()){
            initializeNonIntrusiveMaterials();
        }

        return (nonIntrusiveMaterials.contains(material));
    }

    /**
     * Joins an item's lore lines with newlines; returns an empty string when there is no lore.
     *
     * @param is the item to read
     * @return the newline-joined lore text
     */
    public static String getLoreString(ItemStack is){
        if(is.getItemMeta() == null || is.getItemMeta().getLore() == null || is.getItemMeta().getLore().isEmpty())
            return "";
        return String.join("\n", is.getItemMeta().getLore());
    }

    /**
     * Converts a tick count into a leading-space " H:MM:SS" or " M:SS" string (20 ticks per
     * second) for effect durations.
     *
     * @param ticks the duration in ticks
     * @return the formatted time string with a leading space
     */
    public static String formatTickTime(int ticks){
        // Convert ticks to seconds (20 ticks = 1 second)
        int totalSeconds = ticks / 20;
        
        // Calculate hours, minutes, and seconds
        int hours = totalSeconds / 3600;
        int minutes = (totalSeconds % 3600) / 60;
        int seconds = totalSeconds % 60;
        
        // Format the time string
        if (hours > 0) {
            return " " + String.format("%d:%02d:%02d", hours, minutes, seconds);
        } else {
            return " " + String.format("%d:%02d", minutes, seconds);
        }
    }

    /**
     * Builds a leading-space roman numeral suffix for levels 2 through 5; level 1 gets no suffix
     * and higher levels fall back to the plain number.
     *
     * @param number the level to format
     * @return the suffix string (empty for level 1)
     */
    public static String formatRomanNumerals(int number){
        // only format 2-5, after that just show the number
        if (number < 2) return ""; // dont return on 1
        if(number > 5)
            return " " + String.valueOf(number);
        String[] romanNumerals = {"I", "II", "III", "IV", "V"};
        return " " + romanNumerals[number - 1];
    }

    // Remove white color codes if the message only contains white color codes
    // This can occur since we are building up TextComponents and it adds white color codes to the start of messages
    /**
     * Strips color codes from a message when white is the only color present, cleaning up the
     * white codes that component serialization can prepend.
     *
     * @param message the message to clean
     * @return the message without color codes, or unchanged when other colors are present
     */
    public static String removeColorsIfOnlyWhite(String message){
        String COLOR_CODE_REGEX_NO_WHITE = "([&§][0-9A-EK-ORXa-ek-orx])";
        // Check if there are any non-white color codes in the message
        boolean hasOtherColors = Pattern.compile(COLOR_CODE_REGEX_NO_WHITE).matcher(message).find();
        String msgStr = message;
// TODO: Phase 3 - Replace ChatColor with Paper-native Adventure Component (migration from Spigot/Bukkit to PaperMC)
// See MIGRATION_PLAN.md Phase 3 for details
        if (!hasOtherColors) { msgStr = ChatColor.stripColor(msgStr); }
        return msgStr;
    }

    /**
     * Builds the display component appended after an item's name in shop UIs: enchantments,
     * armor trims, music disc and goat horn details, beehive contents, ominous bottle levels,
     * potion effects, and firework effects.
     *
     * @param item the item to describe
     * @return the component describing the item's special properties
     */
    public static Component getEnchantmentsComponent(ItemStack item){
        Component formattedMessage = Component.empty();

        if(item.getItemMeta() instanceof EnchantmentStorageMeta || item.getEnchantments().size() > 0){
            Map<Enchantment, Integer> enchantsMap;
            if(item.getItemMeta() instanceof EnchantmentStorageMeta){
                enchantsMap = ((EnchantmentStorageMeta) item.getItemMeta()).getStoredEnchants();
            }
            else { enchantsMap = item.getEnchantments(); }

            if(enchantsMap == null || enchantsMap.isEmpty()) return formattedMessage;

            formattedMessage = formattedMessage.append(Component.text(" ["));
            int i=0;
            for(Map.Entry<Enchantment, Integer> entry : enchantsMap.entrySet()){
                formattedMessage = formattedMessage.append(ItemNameUtil.getEnchantmentTranslatable(entry.getKey()));
                formattedMessage = formattedMessage.append(Component.text(formatRomanNumerals(entry.getValue())));
                i++;
                if(i != enchantsMap.size()) formattedMessage = formattedMessage.append(Component.text(", "));
                else formattedMessage = formattedMessage.append(Component.text("]"));
            }
        }

        if(item.getItemMeta() != null && item.getItemMeta() instanceof ArmorMeta){
            ArmorMeta armorMeta = (ArmorMeta) item.getItemMeta();
            if (armorMeta.getTrim() != null) {
                TrimMaterial trimMaterial = armorMeta.getTrim().getMaterial();
                TrimPattern trimPattern = armorMeta.getTrim().getPattern();
                String material = getTrimName(trimMaterial.description(), RegistryKey.TRIM_MATERIAL, trimMaterial, " Material");
                String pattern = getTrimName(trimPattern.description(), RegistryKey.TRIM_PATTERN, trimPattern, " Armor Trim");
                formattedMessage = formattedMessage.append(Component.text(" [" + pattern));
                formattedMessage = formattedMessage.append(Component.text(" (" + material + ")]"));
            }
        }
        
        // Add support for displaying music disc information and goat horn sounds
        if(item.getItemMeta() != null) {
            String itemType = item.getType().name();
            
            // Add support for displaying music disc information
            if(itemType.startsWith("MUSIC_DISC_")) {
                String trackName = itemType.replace("MUSIC_DISC_", "");
                String formattedName = capitalize(trackName.toLowerCase().replace("_", " "));
                formattedMessage = formattedMessage.append(Component.text(" [Song: " + formattedName + "]"));
            }
            // Handle legacy music disc naming that doesn't follow the MUSIC_DISC_ prefix pattern
            else if(itemType.equals("MUSIC_DISC")) { formattedMessage = formattedMessage.append(Component.text(" [Song: Unknown]")); }
            else if(itemType.equals("PIGSTEP")) { formattedMessage = formattedMessage.append(Component.text(" [Song: Pigstep]")); }
            else if(itemType.equals("OTHERSIDE")) { formattedMessage = formattedMessage.append(Component.text(" [Song: Otherside]")); }
            else if(itemType.equals("FIVE")) { formattedMessage = formattedMessage.append(Component.text(" [Song: 5]")); }
            else if(itemType.equals("RELIC")) { formattedMessage = formattedMessage.append(Component.text(" [Song: Relic]")); }
            
            // Add support for displaying goat horn sounds
            else if(itemType.equals("GOAT_HORN")) {
                if (item.getItemMeta() instanceof MusicInstrumentMeta instrumentMeta && instrumentMeta.getInstrument() != null) {
                    MusicInstrument instrument = instrumentMeta.getInstrument();
                    String instrumentName = getMusicInstrumentName(instrument);
                    formattedMessage = formattedMessage.append(Component.text(" [Sound: " + instrumentName + "]"));
                } else {
                    formattedMessage = formattedMessage.append(Component.text(" [Sound: Unknown]"));
                }
            }
            
            // Add support for displaying bee hive/nest information
            else if(itemType.equals("BEE_NEST") || itemType.equals("BEEHIVE")) {
                try {
                    if(item.getItemMeta() instanceof org.bukkit.inventory.meta.BlockStateMeta) {
                        org.bukkit.inventory.meta.BlockStateMeta blockStateMeta = (org.bukkit.inventory.meta.BlockStateMeta) item.getItemMeta();
                        
                        if(blockStateMeta.hasBlockState() && blockStateMeta.getBlockState() instanceof org.bukkit.block.Beehive) {
                            org.bukkit.block.Beehive beehive = (org.bukkit.block.Beehive) blockStateMeta.getBlockState();
                            
                            int honeyLevel = 0;
                            int beeCount = 0;
                            
                            // Get honey level (this is from BlockData)
                            try {
                                org.bukkit.block.data.type.Beehive beehiveData = (org.bukkit.block.data.type.Beehive) beehive.getBlockData();
                                honeyLevel = beehiveData.getHoneyLevel();
                            } catch (Exception e) { }
                            // Get bee count (this is from the entity storage)
                            try { beeCount = beehive.getEntityCount(); } catch (Exception e) {}
                            
                            // Format the message
                            if(honeyLevel > 0 || beeCount > 0) {
                                StringBuilder beeInfo = new StringBuilder(" [");
                                if(honeyLevel > 0) {
                                    beeInfo.append("Honey: ").append(honeyLevel).append("/5");
                                    if(beeCount > 0) { beeInfo.append(", "); }
                                }
                                if(beeCount > 0) { beeInfo.append("Bees: ").append(beeCount); }
                                beeInfo.append("]");
                                formattedMessage = formattedMessage.append(Component.text(beeInfo.toString()));
                            }
                        }
                    }
                } catch (Exception e) { /* Silently handle any exceptions for backward compatibility */ }
            }
        }

        // Add Ominous Bottle support (Bad Omen level)
        if(item.getItemMeta() != null && item.getItemMeta() instanceof org.bukkit.inventory.meta.OminousBottleMeta) {
            org.bukkit.inventory.meta.OminousBottleMeta ominousMeta = (org.bukkit.inventory.meta.OminousBottleMeta) item.getItemMeta();
            int level = ominousMeta.hasAmplifier() ? ominousMeta.getAmplifier() + 1 : 1; // zero based
            formattedMessage = formattedMessage.append(Component.text(" [Bad Omen" + formatRomanNumerals(level) + "]"));
        }

        // Add custom potion formatting
        if(item.getItemMeta() != null && item.getItemMeta() instanceof PotionMeta){
            PotionMeta potionMeta = (PotionMeta) item.getItemMeta();
            if (potionMeta.getBasePotionType() != null) {
                formattedMessage = formattedMessage.append(getPotionEffects(potionMeta.getBasePotionType().getPotionEffects()));
            }
            
            // Check for custom effects
            List<PotionEffect> customEffects = potionMeta.getCustomEffects();
            if(!customEffects.isEmpty()) {
                formattedMessage = formattedMessage.append(getPotionEffects(customEffects));
            }
        }

        // Add detailed firework effect information
        if(item.getItemMeta() != null) {
            // Handle Firework Stars
            if(item.getItemMeta() instanceof org.bukkit.inventory.meta.FireworkEffectMeta) {
                org.bukkit.inventory.meta.FireworkEffectMeta fireworkMeta = (org.bukkit.inventory.meta.FireworkEffectMeta) item.getItemMeta();
                if(fireworkMeta.hasEffect()) {
                    formattedMessage = formattedMessage.append(getFormattedFireworkEffect(fireworkMeta.getEffect(), true));
                }
            }
            // Handle Fireworks
            else if(item.getItemMeta() instanceof FireworkMeta) {
                FireworkMeta fireworkMeta = (FireworkMeta) item.getItemMeta();
                int power = fireworkMeta.getPower();
                
                // Display duration
                if (power == 0) power = 1;
                formattedMessage = formattedMessage.append(Component.text(" [Duration " + power + "]"));
                
                // Display effects
                List<org.bukkit.FireworkEffect> effects = fireworkMeta.getEffects();
                if(effects != null && !effects.isEmpty()) {
                    int effectCount = effects.size();
                    if(effectCount <= 2) {
                        // If there's only one-two effects, show their details
                        for (org.bukkit.FireworkEffect effect : effects) {
                            formattedMessage = formattedMessage.append(getFormattedFireworkEffect(effect, false));
                        }
                    } else {
                        // If there are multiple effects, just show the count
                        formattedMessage = formattedMessage.append(Component.text(" [" + effectCount + " Effects]"));
                    }
                }
            }
        }

        return Component.text(removeColorsIfOnlyWhite(LegacyComponentSerializer.legacy('§').serialize(formattedMessage)));
    }

    /**
     * Formats potion effects as a parenthesized component listing each effect name, level, and
     * duration (instant effects omit the duration).
     *
     * @param effects the effects to format
     * @return the formatted effects component, empty when there are no effects
     */
    private static Component getPotionEffects(List<PotionEffect> effects){
        Component formattedEffects = Component.empty();
        int numEffects = effects.size();
        if (numEffects == 0) return formattedEffects;
        formattedEffects = formattedEffects.append(Component.text(" ("));
        for (int i = 0; i < numEffects; i++) {
            PotionEffect effect = effects.get(i);
            PotionEffectType effectType = effect.getType();
            TranslatableComponent component = Component.translatable(effectType.translationKey());
            String registryPath = ItemNameUtil.getRegistryKeyPath(RegistryKey.MOB_EFFECT, effectType);
            String fallback = ItemNameUtil.readableName(registryPath != null
                    ? registryPath
                    : ItemNameUtil.translationKeyPath(effectType.translationKey()));
            component = component.fallback(fallback.isEmpty() ? "Potion Effect" : fallback);
            formattedEffects = formattedEffects.append(component);
            
            // Show level for all potions, not just those with amplifier > 0
            // For potions with amplifier 0, we don't add any suffix (it's the base level)
            if(effect.getAmplifier() > 0) {
                formattedEffects = formattedEffects.append(Component.text(formatRomanNumerals(effect.getAmplifier() + 1))); // +1 because amplifier is 0-based
            }
            
            // Only add duration for non-instant effects
            // Instant effects like Instant Health and Instant Damage shouldn't show duration
            boolean isInstantEffect = effectType.equals(PotionEffectType.INSTANT_HEALTH) ||
                                     effectType.equals(PotionEffectType.INSTANT_DAMAGE);
            
            if(effect.getDuration() > 0 && !isInstantEffect) {
                formattedEffects = formattedEffects.append(Component.text(formatTickTime(effect.getDuration())));
            }
            
            // if we have more than one effect, add a comma, dont add a comma after the last effect
            if(i < numEffects - 1)
                formattedEffects = formattedEffects.append(Component.text(", "));
        }
        formattedEffects = formattedEffects.append(Component.text(")"));
        return formattedEffects;
    }

    /**
     * Resolves a readable name for an armor trim material or pattern from the registry, falling
     * back to the description component's translation fallback or plain text; a trailing suffix
     * such as " Armor Trim" is removed from the result.
     *
     * @param <T> the registry entry type
     * @param description the trim's description component
     * @param registryKey the registry holding the trim entry
     * @param trim the trim entry to name
     * @param suffix the trailing text to strip from fallback names
     * @return the readable trim name
     */
    private static <T extends Keyed> String getTrimName(Component description, RegistryKey<T> registryKey, T trim, String suffix) {
        String registryPath = ItemNameUtil.getRegistryKeyPath(registryKey, trim);
        if (registryPath != null) {
            return ItemNameUtil.readableName(registryPath);
        }

        if (description instanceof net.kyori.adventure.text.TranslatableComponent translatable) {
            String fallback = translatable.fallback();
            if (fallback != null && !fallback.isBlank()) {
                /** Fallback text carries a display suffix that shop text should not repeat. */
                return removeSuffix(fallback, suffix);
            }
            String keyPath = ItemNameUtil.translationKeyPath(translatable.key());
            if (keyPath != null) {
                /** Names built from the translation key are cleaned the same way. */
                return removeSuffix(ItemNameUtil.readableName(keyPath), suffix);
            }
        }

        /** Plain-text descriptions get the same suffix cleanup. */
        return removeSuffix(PlainTextComponentSerializer.plainText().serialize(description), suffix);
    }

    /**
     * Resolves a goat horn instrument's readable name from the registry, the translation
     * fallback, or the plain description, always dropping the " Goat Horn" suffix.
     *
     * @param instrument the instrument to name
     * @return the readable instrument name
     */
    private static String getMusicInstrumentName(MusicInstrument instrument) {
        String registryPath = ItemNameUtil.getRegistryKeyPath(RegistryKey.INSTRUMENT, instrument);
        if (registryPath != null) {
            return ItemNameUtil.readableName(registryPath).replace(" Goat Horn", "");
        }

        Component description = instrument.description();
        if (description instanceof net.kyori.adventure.text.TranslatableComponent translatable) {
            String fallback = translatable.fallback();
            if (fallback != null && !fallback.isBlank()) {
                return fallback.replace(" Goat Horn", "");
            }
            String keyPath = ItemNameUtil.translationKeyPath(translatable.key());
            if (keyPath != null) {
                return ItemNameUtil.readableName(keyPath).replace(" Goat Horn", "");
            }
        }

        return PlainTextComponentSerializer.plainText().serialize(description).replace(" Goat Horn", "");
    }

    /**
     * Trims the value and removes the given trailing suffix when present.
     *
     * @param value the text to clean
     * @param suffix the trailing text to remove
     * @return the trimmed text without the suffix
     */
    private static String removeSuffix(String value, String suffix) {
        String trimmed = value.trim();
        return trimmed.endsWith(suffix) ? trimmed.substring(0, trimmed.length() - suffix.length()).trim() : trimmed;
    }

    /**
     * Formats a firework effect into a readable string
     * @param effect The firework effect to format
     * @param isFireworkStar Whether this is for a firework star (true) or a firework (false)
     * @return Formatted text component with firework effect information
     */
    private static Component getFormattedFireworkEffect(org.bukkit.FireworkEffect effect, boolean isFireworkStar) {
        Component formattedEffect = Component.empty();
        
        if(effect == null) return formattedEffect;
        
        StringBuilder sb = new StringBuilder();
        
        // Start the formatted string
        sb.append(" [");
        
        // Add the shape
        String shapeName = formatFireworkShape(effect.getType());
        sb.append(shapeName);
        
        // Add special effects
        List<String> specialEffects = new ArrayList<>();
        if(effect.hasTrail()) specialEffects.add("Trail");
        if(effect.hasFlicker()) specialEffects.add("Twinkle");
        
        if(!specialEffects.isEmpty()) {
            sb.append(" (");
            sb.append(String.join(", ", specialEffects));
            sb.append(")");
        }
        
        // Add color information if we have it
        List<org.bukkit.Color> colors = effect.getColors();
        if(colors != null && !colors.isEmpty()) {
            if(colors.size() == 1) {
                // If there's just one color, add it directly
                sb.append(" ").append(formatFireworkColor(colors.get(0)));
            } else if(colors.size() <= 3) {
                // If there are 2-3 colors, list them
                sb.append(" ");
                for(int i = 0; i < colors.size(); i++) {
                    sb.append(formatFireworkColor(colors.get(i)));
                    if(i < colors.size() - 1) sb.append(", ");
                }
            } else {
                // If there are many colors, just show the count
                sb.append(" ").append(colors.size()).append(" Colors");
            }
        }
        
        // Add fade information if available
        List<org.bukkit.Color> fadeColors = effect.getFadeColors();
        if(fadeColors != null && !fadeColors.isEmpty()) {
            if(fadeColors.size() == 1) {
                // If there's just one fade color, add it directly
                sb.append("→").append(formatFireworkColor(fadeColors.get(0)));
            } else if(fadeColors.size() <= 2) {
                // If there are 2 fade colors, list them
                sb.append("→");
                for(int i = 0; i < fadeColors.size(); i++) {
                    sb.append(formatFireworkColor(fadeColors.get(i)));
                    if(i < fadeColors.size() - 1) sb.append(", ");
                }
            } else {
                // If there are many fade colors, just show the count
                sb.append(" → ").append(fadeColors.size()).append(" Fade Colors");
            }
        }
        
        sb.append("]");
        
        formattedEffect = formattedEffect.append(Component.text(sb.toString()));
        return formattedEffect;
    }
    
    /**
     * Formats a firework shape into a readable string
     * @param type The firework effect type
     * @return Formatted shape name
     */
    private static String formatFireworkShape(org.bukkit.FireworkEffect.Type type) {
        switch(type) {
            case BALL:
                return "Small";
            case BALL_LARGE:
                return "Large";
            case STAR:
                return "Star";
            case BURST:
                return "Burst";
            case CREEPER:
                return "Creeper";
            default:
                /** Unmapped shapes fall back to their capitalized type name. */
                return capitalize(type.toString().toLowerCase().replace("_", " "));
        }
    }
    
    /**
     * Formats a color into a readable string
     * @param color The color to format
     * @return Formatted color name
     */
    private static String formatFireworkColor(org.bukkit.Color color) {
        ShopRevanced.getPlugin().getLogger().debug("[formatFireworkColor]     color: " + color.toString());

        // Map common RGB values to color names
        if(color.equals(org.bukkit.Color.WHITE)) return "White";
        if(color.equals(org.bukkit.Color.SILVER)) return "Silver";
        if(color.equals(org.bukkit.Color.GRAY)) return "Gray";
        if(color.equals(org.bukkit.Color.BLACK)) return "Black";
        if(color.equals(org.bukkit.Color.RED)) return "Red";
        if(color.equals(org.bukkit.Color.MAROON)) return "Maroon";
        if(color.equals(org.bukkit.Color.YELLOW)) return "Yellow";
        if(color.equals(org.bukkit.Color.OLIVE)) return "Olive";
        if(color.equals(org.bukkit.Color.LIME)) return "Lime";
        if(color.equals(org.bukkit.Color.GREEN)) return "Green";
        if(color.equals(org.bukkit.Color.AQUA)) return "Aqua";
        if(color.equals(org.bukkit.Color.TEAL)) return "Teal";
        if(color.equals(org.bukkit.Color.BLUE)) return "Blue";
        if(color.equals(org.bukkit.Color.NAVY)) return "Navy";
        if(color.equals(org.bukkit.Color.FUCHSIA)) return "Fuchsia";
        if(color.equals(org.bukkit.Color.PURPLE)) return "Purple";
        if(color.equals(org.bukkit.Color.ORANGE)) return "Orange";

        
        // For dye colors (Minecraft 1.8+)
        try {
            for(org.bukkit.DyeColor dyeColor : org.bukkit.DyeColor.values()) {
                if(dyeColor.getColor().equals(color)) {
                    /** Dye palette matches become capitalized color names. */
                    return capitalize(dyeColor.toString().toLowerCase().replace("_", " "));
                }
                if(dyeColor.getFireworkColor().equals(color)) {
                    /** Firework palette matches use the same capitalized names. */
                    return capitalize(dyeColor.toString().toLowerCase().replace("_", " "));
                }
            }
        } catch(NoSuchMethodError e) {
            // Fallback for older versions that might not have getFireworkColor()
        }
        
        // If no match is found, return a generic "Custom"
        return "Custom";
    }

    /**
     * Populates the non-intrusive material list: every non-solid material except liquids, fire,
     * portals, and mob or player heads, plus all wall signs and the light block.
     */
    private static void initializeNonIntrusiveMaterials(){
        for(Material m : Material.values()){
            try {
                if(!m.isSolid())
                    nonIntrusiveMaterials.add(m);
            } catch (RuntimeException exception) {
                // Some server implementations (e.g. MockBukkit in tests) do not
                // implement Material.isSolid(); treat the material as intrusive.
            }
        }
        nonIntrusiveMaterials.add(Material.WARPED_WALL_SIGN);
        nonIntrusiveMaterials.add(Material.ACACIA_WALL_SIGN);
        nonIntrusiveMaterials.add(Material.BIRCH_WALL_SIGN);
        nonIntrusiveMaterials.add(Material.CRIMSON_WALL_SIGN);
        nonIntrusiveMaterials.add(Material.DARK_OAK_WALL_SIGN);
        nonIntrusiveMaterials.add(Material.JUNGLE_WALL_SIGN);
        nonIntrusiveMaterials.add(Material.OAK_WALL_SIGN);
        nonIntrusiveMaterials.add(Material.SPRUCE_WALL_SIGN);
        nonIntrusiveMaterials.remove(Material.WATER);
        nonIntrusiveMaterials.remove(Material.LAVA);
        nonIntrusiveMaterials.remove(Material.FIRE);
        nonIntrusiveMaterials.remove(Material.END_PORTAL);
        nonIntrusiveMaterials.remove(Material.NETHER_PORTAL);
        nonIntrusiveMaterials.remove(Material.SKELETON_SKULL);
        nonIntrusiveMaterials.remove(Material.WITHER_SKELETON_SKULL);
        nonIntrusiveMaterials.remove(Material.PLAYER_HEAD);
        nonIntrusiveMaterials.remove(Material.CREEPER_HEAD);

        nonIntrusiveMaterials.add(Material.LIGHT);
    }

    /**
     * Returns the facing direction of a directional block such as a chest.
     *
     * @param block the block to inspect
     * @return the facing BlockFace, or null when the block is not directional
     */
    public static BlockFace getDirectionOfChest(Block block){
        if(block.getBlockData() instanceof Directional){
            return ((Directional)block.getBlockData()).getFacing();
        }
        return null;
    }

    //returns if Minecraft version 1.17 or above
    /**
     * Detects Minecraft 1.17 or newer by probing for the {@code LIGHT} material.
     *
     * @return true when the server exposes the LIGHT material
     */
    public static boolean isMCVersion17Plus(){
        //LIGHT only available in MC 1.17+
        try {
            if(Material.LIGHT != null)
                return true;
        } catch (NoSuchFieldError e) {
            return false;
        }
        return false;
    }

    //returns if Minecraft version 1.14 or above
    /**
     * Detects Minecraft 1.14 or newer by probing for the {@code BARREL} material.
     *
     * @return true when the server exposes the BARREL material
     */
    public static boolean isMCVersion14Plus(){
        //LIGHT only available in MC 1.17+
        try {
            if(Material.BARREL != null)
                return true;
        } catch (NoSuchFieldError e) {
            return false;
        }
        return false;
    }

    //this takes a dirty (pre-cleaned) string and finds how much to multiply the final by
    //this utility allows the input of numbers like 1.2k (1200)
    /**
     * Extracts the price suffix from a dirty string such as "1.2k" and returns the configured
     * value for that suffix so the numeric part can be scaled (1.2k scales 1.2 by 1000), or 1
     * when no configured suffix matches.
     *
     * @param text the raw user-entered number text
     * @return the multiplier for the recognized suffix, or 1 without a match
     */
    public static double getMultiplyValue(String text){
        // Remove color formatting, whitespace, and make sure the string is lowercase for matching our suffixes below
// TODO: Phase 3 - Replace ChatColor with Paper-native Adventure Component (migration from Spigot/Bukkit to PaperMC)
// See MIGRATION_PLAN.md Phase 3 for details
        String priceString = ChatColor.stripColor(text).replaceAll("\\s", "").toLowerCase();
        // Get just the suffix from the price string, remove all numbers and decimals
        String priceSuffix = priceString.replaceAll("[0-9.]", "");

        // Load the suffixes from the config values
        NavigableMap<Double, String> configPriceSuffixes = ShopRevanced.getPlugin().getPriceSuffixes();

        // Search for a suffix match
        for (Map.Entry<Double, String> entry : configPriceSuffixes.entrySet()) {
            Double configPriceValue = entry.getKey();
            String configSuffix = entry.getValue().toLowerCase();

            if (priceSuffix.equals(configSuffix)) {
                // Return the value for the suffix from the config
                return configPriceValue;
            }
        }

        // No match so our multiplier is just 1
        return 1;
    }

    /**
     * Strips a dirty input string down to digits, decimal points, and spaces (color codes are
     * removed first) in preparation for number parsing.
     *
     * @param text the raw text to clean
     * @return the text reduced to numeric characters
     */
    public static String cleanNumberText(String text){
        String cleaned = "";
// TODO: Phase 3 - Replace ChatColor with Paper-native Adventure Component (migration from Spigot/Bukkit to PaperMC)
// See MIGRATION_PLAN.md Phase 3 for details
        String toClean = ChatColor.stripColor(text).trim(); // remove color and whitespace not between characters
        for(int i=0; i<toClean.length(); i++) {
            if(Character.isDigit(toClean.charAt(i)))
                cleaned += toClean.charAt(i);
            else if(toClean.charAt(i) == '.')
                cleaned += toClean.charAt(i);
            else if(toClean.charAt(i) == ' ')
                cleaned += toClean.charAt(i);
        }
        return cleaned;
    }

    /**
     * Maps a two-character legacy color code such as "{@code &b}" to its ChatColor, falling back
     * to RESET for unknown codes.
     *
     * @param colorCode the legacy code to look up
     * @return the matching ChatColor, or RESET when the code is unknown
     */
    public static ChatColor getChatColorByCode(String colorCode) {
        switch (colorCode) {
            case "&b":
// TODO: Phase 3 - Replace ChatColor with Paper-native Adventure Component (migration from Spigot/Bukkit to PaperMC)
// See MIGRATION_PLAN.md Phase 3 for details
                return ChatColor.AQUA;
            case "&0":
// TODO: Phase 3 - Replace ChatColor with Paper-native Adventure Component (migration from Spigot/Bukkit to PaperMC)
// See MIGRATION_PLAN.md Phase 3 for details
                return ChatColor.BLACK;
            case "&9":
// TODO: Phase 3 - Replace ChatColor with Paper-native Adventure Component (migration from Spigot/Bukkit to PaperMC)
// See MIGRATION_PLAN.md Phase 3 for details
                return ChatColor.BLUE;
            case "&l":
// TODO: Phase 3 - Replace ChatColor with Paper-native Adventure Component (migration from Spigot/Bukkit to PaperMC)
// See MIGRATION_PLAN.md Phase 3 for details
                return ChatColor.BOLD;
            case "&3":
// TODO: Phase 3 - Replace ChatColor with Paper-native Adventure Component (migration from Spigot/Bukkit to PaperMC)
// See MIGRATION_PLAN.md Phase 3 for details
                return ChatColor.DARK_AQUA;
            case "&1":
// TODO: Phase 3 - Replace ChatColor with Paper-native Adventure Component (migration from Spigot/Bukkit to PaperMC)
// See MIGRATION_PLAN.md Phase 3 for details
                return ChatColor.DARK_BLUE;
            case "&8":
// TODO: Phase 3 - Replace ChatColor with Paper-native Adventure Component (migration from Spigot/Bukkit to PaperMC)
// See MIGRATION_PLAN.md Phase 3 for details
                return ChatColor.DARK_GRAY;
            case "&2":
// TODO: Phase 3 - Replace ChatColor with Paper-native Adventure Component (migration from Spigot/Bukkit to PaperMC)
// See MIGRATION_PLAN.md Phase 3 for details
                return ChatColor.DARK_GREEN;
            case "&5":
// TODO: Phase 3 - Replace ChatColor with Paper-native Adventure Component (migration from Spigot/Bukkit to PaperMC)
// See MIGRATION_PLAN.md Phase 3 for details
                return ChatColor.DARK_PURPLE;
            case "&4":
// TODO: Phase 3 - Replace ChatColor with Paper-native Adventure Component (migration from Spigot/Bukkit to PaperMC)
// See MIGRATION_PLAN.md Phase 3 for details
                return ChatColor.DARK_RED;
            case "&6":
// TODO: Phase 3 - Replace ChatColor with Paper-native Adventure Component (migration from Spigot/Bukkit to PaperMC)
// See MIGRATION_PLAN.md Phase 3 for details
                return ChatColor.GOLD;
            case "&7":
// TODO: Phase 3 - Replace ChatColor with Paper-native Adventure Component (migration from Spigot/Bukkit to PaperMC)
// See MIGRATION_PLAN.md Phase 3 for details
                return ChatColor.GRAY;
            case "&a":
// TODO: Phase 3 - Replace ChatColor with Paper-native Adventure Component (migration from Spigot/Bukkit to PaperMC)
// See MIGRATION_PLAN.md Phase 3 for details
                return ChatColor.GREEN;
            case "&o":
// TODO: Phase 3 - Replace ChatColor with Paper-native Adventure Component (migration from Spigot/Bukkit to PaperMC)
// See MIGRATION_PLAN.md Phase 3 for details
                return ChatColor.ITALIC;
            case "&d":
// TODO: Phase 3 - Replace ChatColor with Paper-native Adventure Component (migration from Spigot/Bukkit to PaperMC)
// See MIGRATION_PLAN.md Phase 3 for details
                return ChatColor.LIGHT_PURPLE;
            case "&k":
// TODO: Phase 3 - Replace ChatColor with Paper-native Adventure Component (migration from Spigot/Bukkit to PaperMC)
// See MIGRATION_PLAN.md Phase 3 for details
                return ChatColor.MAGIC;
            case "&c":
// TODO: Phase 3 - Replace ChatColor with Paper-native Adventure Component (migration from Spigot/Bukkit to PaperMC)
// See MIGRATION_PLAN.md Phase 3 for details
                return ChatColor.RED;
            case "&r":
// TODO: Phase 3 - Replace ChatColor with Paper-native Adventure Component (migration from Spigot/Bukkit to PaperMC)
// See MIGRATION_PLAN.md Phase 3 for details
                return ChatColor.RESET;
            case "&m":
// TODO: Phase 3 - Replace ChatColor with Paper-native Adventure Component (migration from Spigot/Bukkit to PaperMC)
// See MIGRATION_PLAN.md Phase 3 for details
                return ChatColor.STRIKETHROUGH;
            case "&n":
// TODO: Phase 3 - Replace ChatColor with Paper-native Adventure Component (migration from Spigot/Bukkit to PaperMC)
// See MIGRATION_PLAN.md Phase 3 for details
                return ChatColor.UNDERLINE;
            case "&f" :
// TODO: Phase 3 - Replace ChatColor with Paper-native Adventure Component (migration from Spigot/Bukkit to PaperMC)
// See MIGRATION_PLAN.md Phase 3 for details
                return ChatColor.WHITE;
            case "&e":
// TODO: Phase 3 - Replace ChatColor with Paper-native Adventure Component (migration from Spigot/Bukkit to PaperMC)
// See MIGRATION_PLAN.md Phase 3 for details
                return ChatColor.YELLOW;
            default:
// TODO: Phase 3 - Replace ChatColor with Paper-native Adventure Component (migration from Spigot/Bukkit to PaperMC)
// See MIGRATION_PLAN.md Phase 3 for details
                return ChatColor.RESET;
        }
    }

// TODO: Phase 3 - Replace ChatColor with Paper-native Adventure Component (migration from Spigot/Bukkit to PaperMC)
// See MIGRATION_PLAN.md Phase 3 for details
    /**
     * Returns the color of a message's leading legacy code, or null when the message does not
     * start with a usable (non-reset) color code.
     *
     * @param message the message to inspect
     * @return the leading ChatColor, or null when there is no leading code
     */
    public static ChatColor getChatColor(String message) {
        if(message.startsWith("&") && message.length() > 1){
// TODO: Phase 3 - Replace ChatColor with Paper-native Adventure Component (migration from Spigot/Bukkit to PaperMC)
// See MIGRATION_PLAN.md Phase 3 for details
            ChatColor cc = getChatColorByCode(message.substring(0,2));
// TODO: Phase 3 - Replace ChatColor with Paper-native Adventure Component (migration from Spigot/Bukkit to PaperMC)
// See MIGRATION_PLAN.md Phase 3 for details
            if(cc != ChatColor.RESET)
                return cc;
        }
        return null;
    }

    /**
     * Recursively deletes a directory and everything inside it.
     *
     * @param directory the directory to remove
     * @return true if the directory itself was deleted
     */
    public static boolean deleteDirectory(File directory) {
        if(directory.exists()){
            File[] files = directory.listFiles();
            if(null!=files){
                for(int i=0; i<files.length; i++) {
                    if(files[i].isDirectory()) {
                        deleteDirectory(files[i]);
                    }
                    else {
                        files[i].delete();
                    }
                }
            }
        }
        return(directory.delete());
    }

    /**
     * Copies a stream's contents to a file, closing both streams and logging any failure as a
     * warning instead of propagating it.
     *
     * @param in the source stream
     * @param file the destination file
     */
    public static void copy(InputStream in, File file) {
        try {
            OutputStream out = new FileOutputStream(file);
            byte[] buf = new byte[1024];
            int len;
            while ((len = in.read(buf)) > 0) {
                out.write(buf, 0, len);
            }
            out.close();
            in.close();
        } catch (Exception e) {
            ShopRevanced.getPlugin().getLogger().log(Level.WARNING, "Failed to copy stream to file " + file, e);
        }
    }

    private static final byte[] YAML_ITEM_PREFIX = "shop-yaml-v1\n".getBytes(StandardCharsets.UTF_8);

    /**
     * Serializes an ItemStack to a Base64 string via Bukkit's object stream, capping oversized
     * stacks at 64 so serialization succeeds.
     *
     * @param item the item to serialize (its amount is reduced to 64 when larger)
     * @return the Base64-encoded item data
     * @throws IOException if writing the serialized data fails
     */
    public static String itemStackToBase64(ItemStack item) throws IOException {
        ItemStack copy = item.clone();
        if (copy.getAmount() > 64) copy.setAmount(64);

        YamlConfiguration config = new YamlConfiguration();
        config.set("item", copy);
        byte[] yaml = config.saveToString().getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream output = new ByteArrayOutputStream(YAML_ITEM_PREFIX.length + yaml.length);
        output.write(YAML_ITEM_PREFIX);
        output.write(yaml);
        return Base64.getEncoder().encodeToString(output.toByteArray());
    }

    /**
     * Rebuilds an ItemStack previously stored by {@link #itemStackToBase64(ItemStack)}.
     *
     * @param data the Base64-encoded item data
     * @return the deserialized ItemStack
     * @throws IOException if reading or decoding the data fails
     * @throws ClassNotFoundException if the serialized class cannot be resolved
     */
    public static ItemStack itemStackFromBase64(String data) throws IOException, ClassNotFoundException {
        byte[] serialized = Base64.getDecoder().decode(data);
        if (startsWith(serialized, YAML_ITEM_PREFIX)) {
            String yaml = new String(serialized, YAML_ITEM_PREFIX.length,
                    serialized.length - YAML_ITEM_PREFIX.length, StandardCharsets.UTF_8);
            SkullConfigSanitizer.SanitizedYaml sanitized = SkullConfigSanitizer.parse(yaml);
            if (!sanitized.loadSucceeded()) throw new IOException("Unable to read serialized transaction item");
            ItemStack item = sanitized.config().getItemStack("item");
            if (item == null) throw new IOException("Serialized transaction item is missing");
            if (!sanitized.strippedHeadOwners().isEmpty()) {
                UUID owner = sanitized.strippedHeadOwners().get("item");
                if (owner == null || sanitized.strippedHeadOwners().size() != 1) {
                    throw new IOException("Serialized transaction contains a nested unresolved player head");
                }
                if (!PlayerHeadCache.attachCompleteProfile(item, owner)) {
                    PlayerHeadCache.requestResolution(owner);
                    throw new IOException("Serialized transaction player head is not resolved yet");
                }
            }
            return item;
        }

        // Java serialization can construct skull metadata during readObject(). There is no safe
        // byte-level way to distinguish a complete profile from one that queues a remote lookup.
        throw new IOException("Legacy Java-serialized transaction items require an explicit safe migration");
    }

    private static boolean startsWith(byte[] value, byte[] prefix) {
        if (value.length < prefix.length) return false;
        for (int i = 0; i < prefix.length; i++) {
            if (value[i] != prefix[i]) return false;
        }
        return true;
    }

    /**
     * Word-wraps legacy-formatted text into lines of at most the given visible length,
     * re-applying color, hex, and format codes at each break the way the vanilla client would.
     *
     * @param text the legacy-formatted text to wrap
     * @param maxLineLength the maximum visible character count per line
     * @return the wrapped lines, including their color prefixes
     */
    public static List<String> splitStringIntoLines(String text, int maxLineLength) {
        final String HEX_COLOR_CODE_REGEX = "(§x§.§.§.§.§.§.)"; // Hex code format using mc color codes
        final String COLOR_CODE_REGEX = "([&§][0-9A-FK-ORa-fk-or])";

        Matcher matcher = Pattern
            .compile(HEX_COLOR_CODE_REGEX + "|" + COLOR_CODE_REGEX + "| |[^&§\\s]+")
// TODO: Phase 3 - Replace ChatColor with Paper-native Adventure Component (migration from Spigot/Bukkit to PaperMC)
// See MIGRATION_PLAN.md Phase 3 for details
            .matcher(ChatColor.translateAlternateColorCodes('&', text));
        List<String> words = new ArrayList<>();
        while (matcher.find()) {
            words.add(matcher.group());
        }

        StringBuilder currentLine = new StringBuilder();
        List<String> linesByColor = new ArrayList<>();

        String latestColors = "";
        String latestHexColor = ""; // For tracking hex colors
// TODO: Phase 3 - Replace ChatColor with Paper-native Adventure Component (migration from Spigot/Bukkit to PaperMC)
// See MIGRATION_PLAN.md Phase 3 for details
        ChatColor latestColor = ChatColor.WHITE; // Initially white in case user provides no color codes
        boolean isBold = false;
        boolean isItalic = false;
        boolean isStrikethrough = false;
        boolean isUnderlined = false;
        boolean isObfuscated = false;
        for (String word : words) {
            if (ShopRevanced.getPlugin() != null) ShopRevanced.getPlugin().getLogger().hyper("[ShopRevancedMessage.format]     word: " + word);
            
            boolean isStandardColor = word.matches(COLOR_CODE_REGEX);
            boolean isHexColor = word.matches(HEX_COLOR_CODE_REGEX);
            if (isStandardColor || isHexColor) {
                if (isStandardColor) {
// TODO: Phase 3 - Replace ChatColor with Paper-native Adventure Component (migration from Spigot/Bukkit to PaperMC)
// See MIGRATION_PLAN.md Phase 3 for details
                    ChatColor newColor = ChatColor.getByChar(word.charAt(1));
// TODO: Phase 3 - Replace ChatColor with Paper-native Adventure Component (migration from Spigot/Bukkit to PaperMC)
// See MIGRATION_PLAN.md Phase 3 for details
                    if (newColor == ChatColor.BOLD) isBold = true;
// TODO: Phase 3 - Replace ChatColor with Paper-native Adventure Component (migration from Spigot/Bukkit to PaperMC)
// See MIGRATION_PLAN.md Phase 3 for details
                    else if (newColor == ChatColor.ITALIC) isItalic = true;
// TODO: Phase 3 - Replace ChatColor with Paper-native Adventure Component (migration from Spigot/Bukkit to PaperMC)
// See MIGRATION_PLAN.md Phase 3 for details
                    else if (newColor == ChatColor.STRIKETHROUGH) isStrikethrough = true;
// TODO: Phase 3 - Replace ChatColor with Paper-native Adventure Component (migration from Spigot/Bukkit to PaperMC)
// See MIGRATION_PLAN.md Phase 3 for details
                    else if (newColor == ChatColor.UNDERLINE) isUnderlined = true;
// TODO: Phase 3 - Replace ChatColor with Paper-native Adventure Component (migration from Spigot/Bukkit to PaperMC)
// See MIGRATION_PLAN.md Phase 3 for details
                    else if (newColor == ChatColor.MAGIC) isObfuscated = true;
// TODO: Phase 3 - Replace ChatColor with Paper-native Adventure Component (migration from Spigot/Bukkit to PaperMC)
// See MIGRATION_PLAN.md Phase 3 for details
                    else if (newColor == ChatColor.RESET) {
                        if (ShopRevanced.getPlugin() != null) ShopRevanced.getPlugin().getLogger().hyper("[ShopRevancedMessage.format]     matched RESET color code: " + word);
// TODO: Phase 3 - Replace ChatColor with Paper-native Adventure Component (migration from Spigot/Bukkit to PaperMC)
// See MIGRATION_PLAN.md Phase 3 for details
                        latestColor = ChatColor.WHITE;
                        latestHexColor = ""; // Reset hex color when RESET code is found
                        isBold = false;
                        isItalic = false;
                        isStrikethrough = false;
                        isUnderlined = false;
                        isObfuscated = false;
                    } else {
                        latestColor = newColor;
                        latestHexColor = ""; // Clear hex color when a standard color is set
                    }
                } else if (isHexColor) {
                    latestColor = null;
                    latestHexColor = word;
                }

                String newColors = "";
                // Follow vanilla behavior, add colors first, then formatting codes
                // FIRST Add standard color OR hex color
                if (latestColor != null) newColors += latestColor.toString();
                else if (!latestHexColor.isEmpty()) newColors += latestHexColor;
                // SECOND Add formatting codes
// TODO: Phase 3 - Replace ChatColor with Paper-native Adventure Component (migration from Spigot/Bukkit to PaperMC)
// See MIGRATION_PLAN.md Phase 3 for details
                if (isBold) newColors += ChatColor.BOLD;
// TODO: Phase 3 - Replace ChatColor with Paper-native Adventure Component (migration from Spigot/Bukkit to PaperMC)
// See MIGRATION_PLAN.md Phase 3 for details
                if (isItalic) newColors += ChatColor.ITALIC;
// TODO: Phase 3 - Replace ChatColor with Paper-native Adventure Component (migration from Spigot/Bukkit to PaperMC)
// See MIGRATION_PLAN.md Phase 3 for details
                if (isStrikethrough) newColors += ChatColor.STRIKETHROUGH;
// TODO: Phase 3 - Replace ChatColor with Paper-native Adventure Component (migration from Spigot/Bukkit to PaperMC)
// See MIGRATION_PLAN.md Phase 3 for details
                if (isUnderlined) newColors += ChatColor.UNDERLINE;
// TODO: Phase 3 - Replace ChatColor with Paper-native Adventure Component (migration from Spigot/Bukkit to PaperMC)
// See MIGRATION_PLAN.md Phase 3 for details
                if (isObfuscated) newColors += ChatColor.MAGIC;

                if (!latestColors.equals(newColors)) {
                    latestColors = newColors;
                    if (currentLine.toString().contains(" ")) {
                        // New color, add the line and start a new line
// TODO: Phase 3 - Replace ChatColor with Paper-native Adventure Component (migration from Spigot/Bukkit to PaperMC)
// See MIGRATION_PLAN.md Phase 3 for details
                        if (ChatColor.stripColor(currentLine.toString()).length() > 0) {
                            linesByColor.add(currentLine.toString());
                        }
                        // Set the current line to the new color, ignore any old colors
                        currentLine = new StringBuilder(latestColors);
                    } else {
                        // If our current line has text other than color codes, add the latest color code.
// TODO: Phase 3 - Replace ChatColor with Paper-native Adventure Component (migration from Spigot/Bukkit to PaperMC)
// See MIGRATION_PLAN.md Phase 3 for details
                        if (ChatColor.stripColor(currentLine.toString()).length() > 0) {
                            currentLine.append(word);
                        } else {
                            // We are just useless colors, wipe them and start the line again with our current colors.
                            currentLine = new StringBuilder(latestColors);
                        }
                    }
                }

                continue;
            }

            // Also split if the single color line is too long!
// TODO: Phase 3 - Replace ChatColor with Paper-native Adventure Component (migration from Spigot/Bukkit to PaperMC)
// See MIGRATION_PLAN.md Phase 3 for details
            int currentLineLength = ChatColor.stripColor(currentLine.toString()).length();
// TODO: Phase 3 - Replace ChatColor with Paper-native Adventure Component (migration from Spigot/Bukkit to PaperMC)
// See MIGRATION_PLAN.md Phase 3 for details
            int nextWordLength = ChatColor.stripColor(word).length();
            int potentialLength = currentLineLength + nextWordLength;
            if (ShopRevanced.getPlugin() != null) ShopRevanced.getPlugin().getLogger().spam("[ShopRevancedMessage.format]     potentialLength: " + potentialLength + " maxLineLength: " + maxLineLength);
            
            if (word.matches(" ") && potentialLength > maxLineLength) {
                if (ShopRevanced.getPlugin() != null) ShopRevanced.getPlugin().getLogger().spam("[ShopRevancedMessage.format]     adding line: " + currentLine.toString().trim(), true);
                linesByColor.add(currentLine.toString());
                currentLine = new StringBuilder(latestColors);
            } else {
                currentLine.append(word);
            }
        }

        // Append the last line if there's any content left
        if (currentLine.length() > 0) {
            if (ShopRevanced.getPlugin() != null) ShopRevanced.getPlugin().getLogger().spam("[ShopRevancedMessage.format]     adding line: " + currentLine.toString().trim(), true);
            linesByColor.add(currentLine.toString());
        }

        // Now we need to start taking the "blocks" of text and combining them into lines, limited by maxLineLength
        List<String> result = new ArrayList<>();
        currentLine = new StringBuilder();
        for (String line : linesByColor) {
// TODO: Phase 3 - Replace ChatColor with Paper-native Adventure Component (migration from Spigot/Bukkit to PaperMC)
// See MIGRATION_PLAN.md Phase 3 for details
            int lineLengthNoColors = ChatColor.stripColor(line).length();
// TODO: Phase 3 - Replace ChatColor with Paper-native Adventure Component (migration from Spigot/Bukkit to PaperMC)
// See MIGRATION_PLAN.md Phase 3 for details
            int currentLineLengthNoColors = ChatColor.stripColor(currentLine.toString()).length();
            // If we are less than the max line length
            // OR if the line/currentLine is empty add it
            if (
                currentLineLengthNoColors + lineLengthNoColors <= maxLineLength 
                || lineLengthNoColors == 0
                || currentLineLengthNoColors == 0
            ) {
                currentLine.append(line);
            } else {
                result.add(currentLine.toString().trim()); // only trim on final add
                currentLine = new StringBuilder(line);
            }
        }
        if (currentLine.length() > 0) {
            result.add(currentLine.toString().trim()); // only trim on final add
        }
        return result;
    }
}



