package net.skyah.mod;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

final class ValueTables {
    private ValueTables() {
    }

    static final String[] RARITIES = {"COMMON", "UNCOMMON", "RARE", "EPIC", "LEGENDARY", "MYTHIC", "DIVINE",
            "SPECIAL", "VERY_SPECIAL", "ULTIMATE"};

    static Integer rarityToInt(String name) {
        for (int i = 0; i < RARITIES.length; i++) {
            if (RARITIES[i].equals(name)) {
                return i + 1;
            }
        }
        return null;
    }

    static String intToRarity(long tier) {
        return tier >= 1 && tier <= RARITIES.length ? RARITIES[(int) tier - 1] : null;
    }

    private static final String[] REFORGE_STONES = {
            "ambered", "AMBER_MATERIAL", "300000", "blessed", "BLESSED_FRUIT", "10000",
            "bulky", "BULKY_STONE", "300000", "waxed", "BLAZE_WAX", "150000",
            "candied", "CANDY_CORN", "300000", "submerged", "DEEP_SEA_ORB", "750000",
            "fleet", "DIAMONITE", "250000", "dirty", "DIRT_BOTTLE", "50000",
            "fabled", "DRAGON_CLAW", "1000000", "renowned", "DRAGON_HORN", "1000000",
            "spiked", "DRAGON_SCALE", "600000", "perfect", "DIAMOND_ATOM", "600000",
            "coldfusion", "ENTROPY_SUPPRESSOR", "1000000", "giant", "GIANT_TOOTH", "1000000",
            "bountiful", "GOLDEN_BALL", "300000", "stiff", "HARDENED_WOOD", "75000",
            "heated", "HOT_STUFF", "300000", "jerry", "JERRY_STONE", "0",
            "jerry_stone", "JERRY_STONE", "0", "jaded", "JADERALD", "300000",
            "chomp", "KUUDRA_MANDIBLE", "300000", "magnetic", "LAPIS_CRYSTAL", "5000",
            "silky", "LUXURIOUS_SPOOL", "5000", "lucky", "LUCKY_DICE", "300000",
            "gilded", "MIDAS_JEWEL", "5000000", "fortified", "METEOR_SHARD", "150000",
            "moil", "MOIL_LOG", "50000", "cubic", "MOLTEN_CUBE", "75000",
            "necrotic", "NECROMANCER_BROOCH", "300000", "fruitful", "ONYX", "2500",
            "precise", "OPTICAL_LENS", "600000", "stellar", "PETRIFIED_STARFALL", "400000",
            "ancient", "PRECURSOR_GEAR", "50000", "undead", "PREMIUM_FLESH", "150000",
            "mithraic", "PURE_MITHRIL", "250000", "pitchin", "PITCHIN_KOI", "120000",
            "reinforced", "RARE_DIAMOND", "50000", "ridiculous", "RED_NOSE", "150000",
            "loving", "RED_SCARF", "600000", "refined", "REFINED_AMBER", "10000",
            "auspicious", "ROCK_GEMSTONE", "300000", "empowered", "SADAN_BROOCH", "1000000",
            "spiritual", "SPIRIT_DECOY", "1000000", "suspicious", "SUSPICIOUS_VIAL", "1000000",
            "strengthened", "SEARING_STONE", "150000", "glistening", "SHINY_PRISM", "150000",
            "toil", "TOIL_LOG", "10000", "aote_stone", "AOTE_STONE", "5000000",
            "withered", "WITHER_BLOOD", "50000", "headstrong", "SALMON_OPAL", "250000",
            "mossy", "OVERGROWN_GRASS", "300000", "rooted", "BURROWING_SPORES", "300000",
            "festive", "FROZEN_BAUBLE", "400000", "snowy", "TERRY_SNOWGLOBE", "200000",
            "fanged", "FULL_JAW_FANGING_KIT", "100000",
            "blood_soaked", "PRESUMED_GALLON_OF_RED_PAINT", "150000",
            "blood_shot", "SHRIVELED_CORNEA", "1000000", "bloodshot", "SHRIVELED_CORNEA", "1000000", "warped", "ENDSTONE_GEODE", "0",
            "lustrous", "GLEAMING_CRYSTAL", "0", "glacial", "FRIGID_HUSK", "0",
            "coldfused", "ENTROPY_SUPPRESSOR", "0", "moonglade", "MOONGLADE_JEWEL", "0",
            "erudite", "DAEDALUS_NOTES", "0", "deep_fried", "HASHBROWN", "0",
            "overpriced", "OVERPRICED_DRINK", "0", "geometric", "GEOMETRIC_ODDITY", "0",
            "thorny", "BLOOMING_THORNS", "0", "bizarre", "ECCENTRIC_PAINTING", "1000000",
            "majestic", "MORNING_DEW", "0", "treacherous", "RUSTY_ANCHOR", "0", "marshy", "MARSHROOM", "0",
            "dimensional", "TITANIUM_TESSERACT", "0", "scraped", "POCKET_ICEBERG", "0",
            "sunny", "SUNSTONE", "0", "sticky", "EXTREMELY_MILD_ADHESIVE", "0",
            "groovy", "MANGROVE_GEM", "0", "beady", "BEADY_EYES", "0", "blazing", "BLAZEN_SPHERE", "0",
            "blooming", "FLOWERING_BOUQUET", "0", "bustling", "SKYMART_BROCHURE", "0",
            "buzzing", "CLIPPED_WINGS", "0", "calcified", "CALCIFIED_HEART", "0",
            "earthy", "LARGE_WALNUT", "0", "greater_spook", "BOO_STONE", "0", "lunar", "MOONSTONE", "0",
            "mantid", "MANTID_CLAW", "0", "royal", "DWARVEN_TREASURE", "0", "salty", "SALT_CUBE", "0",
            "squeaky", "SQUEAKY_TOY", "0", "trashy", "OVERFLOWING_TRASH_CAN", "0",
    };
    private static final Map<String, String> STONE_OF = new HashMap<>();
    private static final Map<String, Long> APPLY_COST = new HashMap<>();

    static {
        for (int i = 0; i + 2 < REFORGE_STONES.length; i += 3) {
            STONE_OF.putIfAbsent(REFORGE_STONES[i], REFORGE_STONES[i + 1]);
            APPLY_COST.putIfAbsent(REFORGE_STONES[i], Long.parseLong(REFORGE_STONES[i + 2]));
        }
    }

    static String reforgeStone(String name) {
        return STONE_OF.get(name);
    }

    static long reforgeApplyCost(String name) {
        return APPLY_COST.getOrDefault(name, 0L);
    }

    static final Set<String> RELEVANT_REFORGES = Set.of(
            "gilded", "withered", "spiritual", "jaded", "warped", "aote_stone", "toil", "fabled", "giant",
            "submerged", "renowned", "mossy", "rooted", "festive", "lustrous", "glacial", "coldfusion",
            "moonglade", "erudite", "deep_fried", "overpriced", "geometric", "blood_shot", "thorny",
            "ancient", "bizarre", "majestic", "treacherous", "marshy", "dimensional", "scraped", "sunny",
            "sticky", "groovy", "jerry_stone", "beady", "blazing", "blooming", "bustling", "buzzing",
            "calcified", "earthy", "greater_spook", "lunar", "mantid", "royal", "salty", "squeaky",
            "trashy");

    static final Set<String> STACKING_ENCHANTS = Set.of("absorb", "compact", "cultivating", "champion",
            "expertise", "hecatomb", "toxophilite");

    static final int ENCHANT_DEFAULT_MIN = 6;

    private static final String[] ENCHANT_MIN_LIST = {
            "infinite_quiver", "11", "feather_falling", "11", "thunderbolt", "8", "smite", "7",
            "critical", "7", "giant_killer", "7", "luck", "7", "angler", "7", "spiked_hook", "7",
            "caster", "7", "magnet", "7", "luck_of_the_sea", "7", "thunderlord", "7", "lethality", "7",
            "power", "7", "looting_new", "7", "blast_protection", "7", "fire_protection", "7",
            "projectile_protection", "7", "ultimate_bank", "6", "ultimate_jerry", "6", "smoldering", "6",
            "dragon_hunter", "6", "magmarizer", "6", "first_strike", "5", "triple_strike", "5",
            "life_steal", "5", "looting", "5", "scavenger", "5", "syphon", "5", "chance", "5",
            "counter_strike", "5", "experience", "5", "strong_mana", "5", "hardened_mana", "5",
            "cayenne", "5", "reflection", "5", "delicate", "5", "quantum", "5", "rejuvenate", "5",
            "transylvanian", "5", "turbo_potato", "5", "turbo_cactus", "5", "turbo_coco", "5",
            "turbo_pumpkin", "5", "turbo_wheat", "5", "turbo_carrot", "5", "turbo_rose", "5",
            "turbo_melon", "5", "turbo_cane", "5", "turbo_mushrooms", "5", "turbo_warts", "5",
            "turbo_moonflower", "5", "turbo_sunflower", "5", "small_brain", "5",
            "ultimate_no_pain_no_gain", "5", "snipe", "4", "mana_vampire", "4", "charm", "4",
            "ultimate_wise", "4", "ultimate_the_one", "4", "ultimate_habanero_tactics", "4",
            "forest_pledge", "4", "respiration", "4", "ultimate_last_stand", "3", "ultimate_rend", "3",
            "ultimate_swarm", "3", "ultimate_wisdom", "3", "big_brain", "3", "tabasco", "3",
            "fire_aspect", "3", "scuba", "3", "sugar_rush", "3", "bug_blender", "3", "petalfall", "3",
            "karma", "3", "overload", "2", "smarty_pants", "2", "ferocious_mana", "2", "lapidary", "2",
            "stealth", "2",
            "vicious", "1", "prismatic", "1", "compact", "1", "cultivating", "1", "divine_gift", "1",
            "green_thumb", "1", "prosperity", "1", "dedication", "1", "pesterminator", "1",
            "ultimate_refrigerate", "1", "expertise", "1", "paleontologist", "1", "ice_cold", "1",
            "toxophilite", "1", "replenish", "1", "quick_bite", "1", "absorb", "1", "true_protection", "1",
            "feast", "1", "champion", "1", "hecatomb", "1",
    };
    private static final Map<String, Integer> ENCHANT_MIN = new HashMap<>();

    static {
        for (int i = 0; i + 1 < ENCHANT_MIN_LIST.length; i += 2) {
            ENCHANT_MIN.put(ENCHANT_MIN_LIST[i], Integer.parseInt(ENCHANT_MIN_LIST[i + 1]));
        }
    }

    static Integer enchantMinOverride(String name) {
        return ENCHANT_MIN.get(name);
    }

    static String enchantAlias(String name) {
        return switch (name) {
            case "ultimate_reiterate" -> "ultimate_duplex";
            case "pristine" -> "prismatic";
            default -> null;
        };
    }

    static double[] enchantToAttribute(String name) {
        return switch (name) {
            case "cultivating" -> new double[]{0.13, 100_000_000};
            case "champion", "toxophilite" -> new double[]{1.0, 3_000_000};
            case "compact" -> new double[]{6.0, 1_000_000};
            case "hecatomb" -> new double[]{200_000.0, 100};
            case "absorb" -> new double[]{0.1, 50_000_000};
            case "expertise" -> new double[]{1000.0, 15_000};
            default -> null;
        };
    }

    static final Set<String> GEM_QUALITIES = Set.of("ROUGH", "FLAWED", "FINE", "FLAWLESS", "PERFECT");

    static final long[] PET_XP_DELTAS = {
            100, 110, 120, 130, 145, 160, 175, 190, 210, 230, 250, 275, 300, 330, 360, 400, 440, 490, 540,
            600, 660, 730, 800, 880, 960, 1050, 1150, 1260, 1380, 1510, 1650, 1800, 1960, 2130, 2310, 2500,
            2700, 2920, 3160, 3420, 3700, 4000, 4350, 4750, 5200, 5700, 6300, 7000, 7800, 8700, 9700,
            10800, 12000, 13300, 14700, 16200, 17800, 19500, 21300, 23200, 25200, 27400, 29800, 32400,
            35200, 38200, 41400, 44800, 48400, 52200, 56200, 60400, 64800, 69400, 74200, 79200, 84700,
            90700, 97200, 104200, 111700, 119700, 128200, 137200, 146700, 156700, 167700, 179700, 192700,
            206700, 221700, 237700, 254700, 272700, 291700, 311700, 333700, 357700, 383700, 411700, 441700,
            476700, 516700, 561700, 611700, 666700, 726700, 791700, 861700, 936700, 1016700, 1101700,
            1191700, 1286700, 1386700, 1496700, 1616700, 1746700, 1886700, 0, 5555, 1886700, 1886700,
            1886700, 1886700, 1886700, 1886700, 1886700, 1886700, 1886700, 1886700, 1886700, 1886700,
            1886700, 1886700, 1886700, 1886700, 1886700, 1886700, 1886700, 1886700, 1886700, 1886700,
            1886700, 1886700, 1886700, 1886700, 1886700, 1886700, 1886700, 1886700, 1886700, 1886700,
            1886700, 1886700, 1886700, 1886700, 1886700, 1886700, 1886700, 1886700, 1886700, 1886700,
            1886700, 1886700, 1886700, 1886700, 1886700, 1886700, 1886700, 1886700, 1886700, 1886700,
            1886700, 1886700, 1886700, 1886700, 1886700, 1886700, 1886700, 1886700, 1886700, 1886700,
            1886700, 1886700, 1886700, 1886700, 1886700, 1886700, 1886700, 1886700, 1886700, 1886700,
            1886700, 1886700, 1886700, 1886700, 1886700, 1886700, 1886700, 1886700, 1886700, 1886700,
            1886700, 1886700, 1886700, 1886700, 1886700, 1886700, 1886700, 1886700, 1886700, 1886700,
            1886700, 1886700, 1886700, 1886700, 1886700, 1886700,
    };

    static boolean isHighLevelPet(String nameOrTag) {
        String upper = nameOrTag.trim().toUpperCase(java.util.Locale.ROOT);
        String type = upper.startsWith("PET_") ? upper.substring(4) : upper;
        return type.equals("GOLDEN_DRAGON") || type.equals("JADE_DRAGON") || type.equals("ROSE_DRAGON");
    }

    static int petMaxLevel(String petType) {
        return isHighLevelPet(petType) ? 200 : 100;
    }

    static int petRarityXpOffset(String rarity) {
        return switch (rarity.trim().toUpperCase(java.util.Locale.ROOT)) {
            case "UNCOMMON" -> 6;
            case "RARE" -> 11;
            case "EPIC" -> 16;
            case "LEGENDARY", "MYTHIC" -> 20;
            default -> 0;
        };
    }

    static double petXpForLevel(String rarity, long level) {
        int offset = petRarityXpOffset(rarity);
        int steps = (int) (Math.max(1, Math.min(200, level)) - 1);
        double sum = 0;
        for (int i = offset; i < offset + steps && i < PET_XP_DELTAS.length; i++) {
            sum += PET_XP_DELTAS[i];
        }
        return sum;
    }

    static long petLevelFromExp(String petType, String rarity, double exp) {
        int offset = petRarityXpOffset(rarity);
        int max = petMaxLevel(petType);
        long level = 1;
        double needed = 0;
        for (int i = offset; i < PET_XP_DELTAS.length; i++) {
            if (level >= max) {
                break;
            }
            needed += PET_XP_DELTAS[i];
            if (exp + 1e-6 >= needed) {
                level++;
            } else {
                break;
            }
        }
        return level;
    }

    static String dropOneRarity(String rarity) {
        return switch (rarity.trim().toUpperCase(java.util.Locale.ROOT)) {
            case "MYTHIC" -> "LEGENDARY";
            case "LEGENDARY" -> "EPIC";
            case "EPIC" -> "RARE";
            case "RARE" -> "UNCOMMON";
            default -> "COMMON";
        };
    }

    static final Set<String> COLOR_IGNORE_TAGS = Set.of("VELVET_TOP_HAT", "CASHMERE_JACKET", "SATIN_TROUSERS",
            "OXFORD_SHOES");

    private static final String DEFAULT_ARMOR_COLORS =
            "ABYSSAL_BOOTS=14,102,109 ABYSSAL_CHESTPLATE=14,102,109 ABYSSAL_LEGGINGS=14,102,109 " +
            "ADAPTIVE_BOOTS=191,188,178 ADAPTIVE_CHESTPLATE=191,188,178 ADAPTIVE_LEGGINGS=191,188,178 " +
            "ANGLER_BOOTS=11,0,79 ANGLER_CHESTPLATE=11,0,79 ANGLER_LEGGINGS=11,0,79 " +
            "ARACHNE_BOOTS=139,0,0 ARACHNE_CHESTPLATE=139,0,0 ARACHNE_LEGGINGS=139,0,0 " +
            "ARMOR_OF_MAGMA_BOOTS=255,147,0 ARMOR_OF_MAGMA_CHESTPLATE=255,147,0 " +
            "ARMOR_OF_MAGMA_HELMET=255,147,0 ARMOR_OF_MAGMA_LEGGINGS=255,147,0 " +
            "ARMOR_OF_THE_RESISTANCE_BOOTS=159,134,9 ARMOR_OF_THE_RESISTANCE_LEGGINGS=222,188,21 " +
            "ARMOR_OF_YOG_BOOTS=200,50,0 ARMOR_OF_YOG_CHESTPLATE=200,50,0 ARMOR_OF_YOG_HELMET=200,50,0 " +
            "ARMOR_OF_YOG_LEGGINGS=200,50,0 AURORA_BOOTS=97,132,252 AURORA_CHESTPLATE=40,65,241 " +
            "AURORA_LEGGINGS=63,86,251 BACKWATER_BOOTS=1,125,49 BACKWATER_CHESTPLATE=1,125,49 " +
            "BACKWATER_LEGGINGS=1,125,49 BAT_PERSON_BOOTS=0,0,0 BAT_PERSON_CHESTPLATE=0,0,0 " +
            "BAT_PERSON_LEGGINGS=0,0,0 BERSERKER_BOOTS=255,212,39 BERSERKER_CHESTPLATE=255,163,59 " +
            "BERSERKER_LEGGINGS=255,183,39 BIOHAZARD_BOOTS=255,172,0 BIOHAZARD_LEGGINGS=255,172,0 " +
            "BIOHAZARD_SUIT=255,172,0 BLAZE_BOOTS=247,218,51 BLAZE_CHESTPLATE=247,218,51 " +
            "BLAZE_LEGGINGS=247,218,51 BOUNCY_BOOTS=173,255,47 BOUNCY_CHESTPLATE=173,255,47 " +
            "BOUNCY_HELMET=173,255,47 BOUNCY_LEGGINGS=173,255,47 BURNED_PANTS=12,12,150 " +
            "BURNING_AURORA_BOOTS=97,132,252 BURNING_AURORA_CHESTPLATE=40,65,241 " +
            "BURNING_AURORA_LEGGINGS=63,86,251 BURNING_CRIMSON_BOOTS=230,83,0 " +
            "BURNING_CRIMSON_CHESTPLATE=255,111,12 BURNING_CRIMSON_LEGGINGS=230,97,5 " +
            "BURNING_FERVOR_BOOTS=7,166,116 BURNING_FERVOR_CHESTPLATE=240,71,41 " +
            "BURNING_FERVOR_LEGGINGS=23,191,137 BURNING_HOLLOW_BOOTS=227,255,250 " +
            "BURNING_HOLLOW_CHESTPLATE=255,203,13 BURNING_HOLLOW_LEGGINGS=255,246,163 " +
            "BURNING_TERROR_BOOTS=124,68,236 BURNING_TERROR_CHESTPLATE=62,5,175 " +
            "BURNING_TERROR_LEGGINGS=93,35,209 CACTUS_BOOTS=0,255,0 CACTUS_CHESTPLATE=0,255,0 " +
            "CACTUS_HELMET=0,255,0 CACTUS_LEGGINGS=0,255,0 CANOPY_BOOTS=51,25,0 " +
            "CANOPY_CHESTPLATE=0,102,51 CANOPY_LEGGINGS=0,102,0 CELESTE_BOOTS=255,142,182 " +
            "CELESTE_CHESTPLATE=255,142,222 CELESTE_HELMET=212,142,242 CELESTE_LEGGINGS=255,142,202 " +
            "CHALLENGER_BOOTS=42,91,72 CHALLENGER_LEGGINGS=42,91,72 CHARLIE_TROUSERS=246,222,81 " +
            "CHEAP_TUXEDO_BOOTS=56,56,56 CHEAP_TUXEDO_CHESTPLATE=56,56,56 " +
            "CHEAP_TUXEDO_LEGGINGS=199,199,199 CHESTPLATE_OF_THE_PACK=255,0,0 CHICKEN_LEGGS=255,242,0 " +
            "CREEPER_LEGGINGS=122,232,44 CRIMSON_BOOTS=230,83,0 CRIMSON_CHESTPLATE=255,111,12 " +
            "CRIMSON_LEGGINGS=230,97,5 CROPIE_BOOTS=187,101,53 CROPIE_CHESTPLATE=122,41,0 " +
            "CROPIE_LEGGINGS=148,69,31 CRYPT_WITHERLORD_BOOTS=69,1,1 CRYPT_WITHERLORD_CHESTPLATE=69,1,1 " +
            "CRYPT_WITHERLORD_HELMET=69,1,1 CRYPT_WITHERLORD_LEGGINGS=69,1,1 CRYSTAL_BOOTS=252,243,255 " +
            "CRYSTAL_CHESTPLATE=252,243,255 CRYSTAL_HELMET=252,243,255 CRYSTAL_LEGGINGS=252,243,255 " +
            "ELEANOR_CAP=255,215,0 ELEANOR_SLIPPERS=255,215,0 ELEANOR_TROUSERS=255,215,0 " +
            "ELEANOR_TUNIC=255,215,0 ELEGANT_TUXEDO_BOOTS=25,25,25 ELEGANT_TUXEDO_CHESTPLATE=25,25,25 " +
            "ELEGANT_TUXEDO_LEGGINGS=254,253,252 EMERALD_ARMOR_BOOTS=0,255,0 " +
            "EMERALD_ARMOR_CHESTPLATE=0,255,0 EMERALD_ARMOR_HELMET=0,255,0 " +
            "EMERALD_ARMOR_LEGGINGS=0,255,0 EMPEROR_LEGGINGS=153,13,0 EMPEROR_ROBES=153,13,0 " +
            "EMPEROR_SHOES=153,13,0 EXCEEDINGLY_COMFY_SNEAKERS=56,0,36 FAIRY_BOOTS=255,204,229 " +
            "FAIRY_CHESTPLATE=255,102,178 FAIRY_HELMET=255,51,153 FAIRY_LEGGINGS=255,153,204 " +
            "FALLEN_STAR_BOOTS=88,97,88 FALLEN_STAR_CHESTPLATE=88,97,88 FALLEN_STAR_LEGGINGS=88,97,88 " +
            "FANCY_TUXEDO_BOOTS=51,42,42 FANCY_TUXEDO_CHESTPLATE=51,42,42 " +
            "FANCY_TUXEDO_LEGGINGS=212,212,212 FARMER_BOOTS=204,85,0 FARM_ARMOR_BOOTS=255,215,0 " +
            "FARM_ARMOR_CHESTPLATE=255,215,0 FARM_ARMOR_HELMET=255,215,0 FARM_ARMOR_LEGGINGS=255,215,0 " +
            "FARM_SUIT_CHESTPLATE=236,4,31 FARM_SUIT_HELMET=253,232,98 FARM_SUIT_LEGGINGS=74,72,132 " +
            "FEMURGROWTH_LEGGINGS=72,255,0 FERMENTO_BOOTS=131,176,59 FERMENTO_CHESTPLATE=88,137,12 " +
            "FERMENTO_LEGGINGS=106,156,27 FERVOR_BOOTS=7,166,116 FERVOR_CHESTPLATE=240,71,41 " +
            "FERVOR_LEGGINGS=23,191,137 FIERY_AURORA_BOOTS=97,132,252 FIERY_AURORA_CHESTPLATE=40,65,241 " +
            "FIERY_AURORA_LEGGINGS=63,86,251 FIERY_CRIMSON_BOOTS=230,83,0 " +
            "FIERY_CRIMSON_CHESTPLATE=255,111,12 FIERY_CRIMSON_LEGGINGS=230,97,5 " +
            "FIERY_FERVOR_BOOTS=7,166,116 FIERY_FERVOR_CHESTPLATE=240,71,41 " +
            "FIERY_FERVOR_LEGGINGS=23,191,137 FIERY_HOLLOW_BOOTS=227,255,250 " +
            "FIERY_HOLLOW_CHESTPLATE=255,203,13 FIERY_HOLLOW_LEGGINGS=255,246,163 " +
            "FIERY_TERROR_BOOTS=124,68,236 FIERY_TERROR_CHESTPLATE=62,5,175 " +
            "FIERY_TERROR_LEGGINGS=93,35,209 FIG_BOOTS=28,151,89 FIG_CHESTPLATE=28,151,89 " +
            "FIG_LEGGINGS=28,151,89 FINAL_DESTINATION_BOOTS=10,0,17 FINAL_DESTINATION_CHESTPLATE=10,0,17 " +
            "FINAL_DESTINATION_LEGGINGS=255,117,255 FLAMING_CHESTPLATE=237,102,18 " +
            "FROZEN_BLAZE_BOOTS=160,218,239 FROZEN_BLAZE_CHESTPLATE=160,218,239 " +
            "FROZEN_BLAZE_LEGGINGS=160,218,239 GENERALS_ARMOR_OF_THE_RESISTANCE_BOOTS=159,134,9 " +
            "GENERALS_ARMOR_OF_THE_RESISTANCE_LEGGINGS=222,188,21 GHOST_BOOTS=128,128,128 " +
            "GLACITE_BOOTS=3,252,248 GLACITE_CHESTPLATE=3,252,248 GLACITE_LEGGINGS=3,252,248 " +
            "GLOSSY_MINERAL_BOOTS=91,13,174 GLOSSY_MINERAL_CHESTPLATE=91,13,174 " +
            "GLOSSY_MINERAL_LEGGINGS=91,13,174 GOBLIN_BOOTS=55,176,66 GOBLIN_CHESTPLATE=55,176,66 " +
            "GOBLIN_LEGGINGS=55,176,66 GREAT_SPOOK_BOOTS=153,51,153 GREAT_SPOOK_CHESTPLATE=153,51,153 " +
            "GREAT_SPOOK_HELMET=153,51,153 GREAT_SPOOK_LEGGINGS=153,51,153 GROWTH_BOOTS=0,190,0 " +
            "GROWTH_CHESTPLATE=0,190,0 GROWTH_HELMET=0,190,0 GROWTH_LEGGINGS=0,190,0 " +
            "GUARDIAN_CHESTPLATE=17,115,145 GUNTHER_SNEAKERS=79,40,134 HEAT_BOOTS=179,179,179 " +
            "HEAT_CHESTPLATE=179,179,179 HEAT_HELMET=179,179,179 HEAT_LEGGINGS=179,179,179 " +
            "HEAVY_BOOTS=255,255,255 HEAVY_CHESTPLATE=130,130,130 HEAVY_HELMET=255,255,255 " +
            "HEAVY_LEGGINGS=130,130,130 HELIANTHUS_LEGGINGS=255,229,1 HELIX_ARMOR_BOOTS=226,90,22 " +
            "HELIX_ARMOR_CHESTPLATE=226,90,22 HELIX_ARMOR_LEGGINGS=226,90,22 " +
            "HELMET_OF_THE_PACK=255,255,255 HOLLOW_BOOTS=227,255,250 HOLLOW_CHESTPLATE=255,203,13 " +
            "HOLLOW_LEGGINGS=255,246,163 HOLY_DRAGON_BOOTS=71,209,71 HOLY_DRAGON_CHESTPLATE=71,209,71 " +
            "HOLY_DRAGON_LEGGINGS=71,209,71 HOT_AURORA_BOOTS=97,132,252 HOT_AURORA_CHESTPLATE=40,65,241 " +
            "HOT_AURORA_LEGGINGS=63,86,251 HOT_CRIMSON_BOOTS=230,83,0 HOT_CRIMSON_CHESTPLATE=255,111,12 " +
            "HOT_CRIMSON_LEGGINGS=230,97,5 HOT_FERVOR_BOOTS=7,166,116 HOT_FERVOR_CHESTPLATE=240,71,41 " +
            "HOT_FERVOR_LEGGINGS=23,191,137 HOT_HOLLOW_BOOTS=227,255,250 " +
            "HOT_HOLLOW_CHESTPLATE=255,203,13 HOT_HOLLOW_LEGGINGS=255,246,163 " +
            "HOT_TERROR_BOOTS=124,68,236 HOT_TERROR_CHESTPLATE=62,5,175 HOT_TERROR_LEGGINGS=93,35,209 " +
            "HYDRA1_BOOTS=16,21,85 HYDRA1_CHESTPLATE=16,21,85 HYDRA1_LEGGINGS=16,21,85 " +
            "INFERNAL_AURORA_BOOTS=97,132,252 INFERNAL_AURORA_CHESTPLATE=40,65,241 " +
            "INFERNAL_AURORA_LEGGINGS=63,86,251 INFERNAL_CRIMSON_BOOTS=230,83,0 " +
            "INFERNAL_CRIMSON_CHESTPLATE=255,111,12 INFERNAL_CRIMSON_LEGGINGS=230,97,5 " +
            "INFERNAL_FERVOR_BOOTS=7,166,116 INFERNAL_FERVOR_CHESTPLATE=240,71,41 " +
            "INFERNAL_FERVOR_LEGGINGS=23,191,137 INFERNAL_HOLLOW_BOOTS=227,255,250 " +
            "INFERNAL_HOLLOW_CHESTPLATE=255,203,13 INFERNAL_HOLLOW_LEGGINGS=255,246,163 " +
            "INFERNAL_TERROR_BOOTS=124,68,236 INFERNAL_TERROR_CHESTPLATE=62,5,175 " +
            "INFERNAL_TERROR_LEGGINGS=93,35,209 KELLY_TSHIRT=255,255,255 LAPIS_ARMOR_BOOTS=0,0,255 " +
            "LAPIS_ARMOR_CHESTPLATE=0,0,255 LAPIS_ARMOR_LEGGINGS=0,0,255 LEAFLET_BOOTS=77,204,77 " +
            "LEAFLET_CHESTPLATE=77,204,77 LEAFLET_LEGGINGS=77,204,77 MAGMA_LORD_BOOTS=111,15,8 " +
            "MAGMA_LORD_CHESTPLATE=111,15,8 MAGMA_LORD_LEGGINGS=111,15,8 MELODY_SHOES=141,53,146 " +
            "MELON_BOOTS=154,85,0 MELON_CHESTPLATE=248,208,134 MELON_LEGGINGS=200,151,58 " +
            "MERCENARY_BOOTS=224,252,247 METAL_CHESTPLATE=217,217,217 MINERAL_BOOTS=204,229,255 " +
            "MINERAL_CHESTPLATE=204,229,255 MINERAL_LEGGINGS=204,229,255 MINER_OUTFIT_BOOTS=122,121,100 " +
            "MINER_OUTFIT_CHESTPLATE=122,121,100 MINER_OUTFIT_HELMET=122,121,100 " +
            "MINER_OUTFIT_LEGGINGS=122,121,100 MINING_CORE=255,0,0 MINOS_HUNTER_BOOTS=48,75,78 " +
            "MINOS_HUNTER_CHESTPLATE=255,10,10 MINOS_HUNTER_LEGGINGS=255,10,10 MOOGMA_LEGGINGS=206,44,44 " +
            "MUSHROOM_BOOTS=255,0,0 MUSHROOM_CHESTPLATE=255,0,0 MUSHROOM_HELMET=255,0,0 " +
            "MUSHROOM_LEGGINGS=255,0,0 MUSIC_PANTS=4,207,211 MYTHOS_BOOTS=124,55,86 " +
            "MYTHOS_LEGGINGS=124,55,86 NECROMANCER_LORD_BOOTS=64,3,82 NECROMANCER_LORD_CHESTPLATE=0,0,0 " +
            "NECROMANCER_LORD_LEGGINGS=55,1,71 NUTCRACKER_BOOTS=70,52,58 NUTCRACKER_CHESTPLATE=252,47,60 " +
            "NUTCRACKER_LEGGINGS=255,249,235 OBSIDIAN_CHESTPLATE=0,0,0 OLD_DRAGON_BOOTS=240,230,170 " +
            "OLD_DRAGON_CHESTPLATE=240,230,170 OLD_DRAGON_LEGGINGS=240,230,170 " +
            "ORANGE_CHESTPLATE=255,70,0 PARTY_HAT=0,255,0 POWER_WITHER_BOOTS=231,110,60 " +
            "POWER_WITHER_CHESTPLATE=231,65,60 POWER_WITHER_LEGGINGS=231,92,60 PRIMORDIAL_BOOTS=14,23,54 " +
            "PRIMORDIAL_CHESTPLATE=14,23,54 PRIMORDIAL_LEGGINGS=14,23,54 " +
            "PROTECTOR_DRAGON_BOOTS=153,151,139 PROTECTOR_DRAGON_CHESTPLATE=153,151,139 " +
            "PROTECTOR_DRAGON_LEGGINGS=153,151,139 PUMPKIN_BOOTS=172,57,0 PUMPKIN_CHESTPLATE=255,167,63 " +
            "PUMPKIN_LEGGINGS=255,142,9 RABBIT_BOOTS=203,210,219 RABBIT_CHESTPLATE=203,210,219 " +
            "RABBIT_LEGGINGS=203,210,219 RAMPART_BOOTS=223,46,6 RAMPART_CHESTPLATE=223,46,6 " +
            "RAMPART_LEGGINGS=223,46,6 RANCHERS_BOOTS=0,0,0 REAPER_BOOTS=27,27,27 " +
            "REAPER_CHESTPLATE=27,27,27 REAPER_LEGGINGS=27,27,27 RED_SWEATER=255,0,0 " +
            "ROTTEN_BOOTS=158,112,3 ROTTEN_CHESTPLATE=1,125,49 ROTTEN_HELMET=158,112,3 " +
            "ROTTEN_LEGGINGS=1,125,49 SALMON_BOOTS=193,60,15 SALMON_BOOTS_NEW=193,60,15 " +
            "SALMON_CHESTPLATE=168,43,118 SALMON_CHESTPLATE_NEW=168,43,118 SALMON_HELMET=193,60,15 " +
            "SALMON_HELMET_NEW=193,60,15 SALMON_LEGGINGS=168,43,118 SALMON_LEGGINGS_NEW=168,43,118 " +
            "SEA_WALKER_BOOTS=16,97,110 SEA_WALKER_CHESTPLATE=16,97,110 SEA_WALKER_LEGGINGS=16,97,110 " +
            "SHADOW_ASSASSIN_BOOTS=0,0,0 SHADOW_ASSASSIN_CHESTPLATE=0,0,0 SHADOW_ASSASSIN_LEGGINGS=0,0,0 " +
            "SHARK_SCALE_BOOTS=0,44,166 SHARK_SCALE_CHESTPLATE=0,44,166 SHARK_SCALE_LEGGINGS=0,44,166 " +
            "SHIMMERING_LIGHT_SLIPPERS=7,3,27 SHIMMERING_LIGHT_TROUSERS=7,3,27 " +
            "SHIMMERING_LIGHT_TUNIC=7,3,27 SKELETON_GRUNT_BOOTS=225,235,52 " +
            "SKELETON_GRUNT_CHESTPLATE=225,235,52 SKELETON_GRUNT_HELMET=225,235,52 " +
            "SKELETON_GRUNT_LEGGINGS=225,235,52 SKELETON_LORD_BOOTS=38,129,5 " +
            "SKELETON_LORD_CHESTPLATE=38,129,5 SKELETON_LORD_LEGGINGS=38,129,5 " +
            "SKELETON_MASTER_BOOTS=255,107,11 SKELETON_MASTER_CHESTPLATE=255,107,11 " +
            "SKELETON_MASTER_HELMET=255,107,11 SKELETON_MASTER_LEGGINGS=255,107,11 " +
            "SKELETON_SOLDIER_BOOTS=255,188,11 SKELETON_SOLDIER_CHESTPLATE=255,188,11 " +
            "SKELETON_SOLDIER_HELMET=255,188,11 SKELETON_SOLDIER_LEGGINGS=255,188,11 " +
            "SKELETOR_BOOTS=145,143,137 SKELETOR_CHESTPLATE=145,143,137 SKELETOR_LEGGINGS=145,143,137 " +
            "SLUG_BOOTS=39,97,20 SNAKE_IN_A_BOOT=26,0,76 SNORKELING_BOOTS=0,0,0 " +
            "SNORKELING_CHESTPLATE=0,0,0 SNORKELING_LEGGINGS=0,0,0 SNOW_SUIT_BOOTS=255,255,255 " +
            "SNOW_SUIT_CHESTPLATE=255,255,255 SNOW_SUIT_LEGGINGS=255,255,255 SPEEDSTER_BOOTS=224,252,247 " +
            "SPEEDSTER_CHESTPLATE=224,252,247 SPEEDSTER_HELMET=224,252,247 " +
            "SPEEDSTER_LEGGINGS=224,252,247 SPEED_WITHER_BOOTS=137,105,200 " +
            "SPEED_WITHER_CHESTPLATE=74,20,183 SPEED_WITHER_LEGGINGS=93,47,185 SPONGE_BOOTS=255,220,81 " +
            "SPONGE_CHESTPLATE=255,220,81 SPONGE_LEGGINGS=255,220,81 SPOOKY_BOOTS=96,96,96 " +
            "SPOOKY_CHESTPLATE=96,96,96 SPOOKY_LEGGINGS=96,96,96 SQUASH_BOOTS=19,86,30 " +
            "SQUASH_CHESTPLATE=3,67,14 SQUASH_LEGGINGS=12,74,22 SQUID_BOOTS=0,0,0 SQUIRE_BOOTS=84,84,84 " +
            "STARLIGHT_BOOTS=212,0,255 STARLIGHT_CHESTPLATE=212,0,255 STARRED_ADAPTIVE_BOOTS=191,188,178 " +
            "STARRED_ADAPTIVE_CHESTPLATE=191,188,178 STARRED_ADAPTIVE_LEGGINGS=191,188,178 " +
            "STARRED_SHADOW_ASSASSIN_BOOTS=0,0,0 STARRED_SHADOW_ASSASSIN_CHESTPLATE=0,0,0 " +
            "STARRED_SHADOW_ASSASSIN_LEGGINGS=0,0,0 STARRED_THORNS_BOOTS=191,191,191 " +
            "STEEL_CHESTPLATE=217,217,217 STONE_CHESTPLATE=217,217,217 STRONG_DRAGON_BOOTS=240,209,36 " +
            "STRONG_DRAGON_CHESTPLATE=217,30,65 STRONG_DRAGON_LEGGINGS=224,148,25 " +
            "SUPERIOR_DRAGON_BOOTS=242,93,24 SUPERIOR_DRAGON_CHESTPLATE=242,223,17 " +
            "SUPERIOR_DRAGON_LEGGINGS=242,223,17 SUPER_HEAVY_BOOTS=230,230,230 " +
            "SUPER_HEAVY_CHESTPLATE=90,100,100 SUPER_HEAVY_HELMET=230,230,230 " +
            "SUPER_HEAVY_LEGGINGS=90,100,100 S_LOGO_CHESTPLATE=255,215,0 TANK_MINER_LEGGINGS=122,121,100 " +
            "TANK_WITHER_BOOTS=136,131,126 TANK_WITHER_CHESTPLATE=69,65,60 " +
            "TANK_WITHER_LEGGINGS=101,96,90 TARANTULA_BOOTS=0,0,0 TARANTULA_CHESTPLATE=0,0,0 " +
            "TARANTULA_HELMET=0,0,0 TARANTULA_LEGGINGS=0,0,0 TERROR_BOOTS=124,68,236 " +
            "TERROR_CHESTPLATE=62,5,175 TERROR_LEGGINGS=93,35,209 THERMODYNAMIC_BOOTS=255,112,10 " +
            "THERMODYNAMIC_CHESTPLATE=255,112,10 THERMODYNAMIC_LEGGINGS=255,112,10 " +
            "THORNS_BOOTS=191,191,191 THUNDER_BOOTS=36,221,229 THUNDER_CHESTPLATE=36,221,229 " +
            "THUNDER_LEGGINGS=36,221,229 UGLY_BOOTS=51,51,255 UNSTABLE_DRAGON_BOOTS=178,18,227 " +
            "UNSTABLE_DRAGON_CHESTPLATE=178,18,227 UNSTABLE_DRAGON_LEGGINGS=178,18,227 " +
            "VANGUARD_BOOTS=53,136,255 VANGUARD_CHESTPLATE=53,136,255 VANGUARD_LEGGINGS=53,136,255 " +
            "WATCHER_BOOTS=0,0,0 WATCHER_CHESTPLATE=0,0,0 WATCHER_LEGS=0,0,0 WEREWOLF_BOOTS=29,17,5 " +
            "WEREWOLF_CHESTPLATE=29,17,5 WEREWOLF_LEGGINGS=29,17,5 WISE_DRAGON_BOOTS=41,240,233 " +
            "WISE_DRAGON_CHESTPLATE=41,240,233 WISE_DRAGON_LEGGINGS=41,240,233 " +
            "WISE_WITHER_BOOTS=28,212,228 WISE_WITHER_CHESTPLATE=23,147,196 " +
            "WISE_WITHER_LEGGINGS=23,168,196 WITHER_BOOTS=0,0,0 WITHER_CHESTPLATE=0,0,0 " +
            "WITHER_LEGGINGS=0,0,0 WYLD_BOOTS=21,73,24 WYLD_LEGGINGS=53,183,59 " +
            "YOUNG_DRAGON_BOOTS=221,228,240 YOUNG_DRAGON_CHESTPLATE=221,228,240 " +
            "YOUNG_DRAGON_LEGGINGS=221,228,240 ZOMBIE_COMMANDER_BOOTS=213,18,48 " +
            "ZOMBIE_COMMANDER_CHESTPLATE=213,18,48 ZOMBIE_COMMANDER_HELMET=213,18,48 " +
            "ZOMBIE_COMMANDER_LEGGINGS=213,18,48 ZOMBIE_LORD_BOOTS=155,1,193 " +
            "ZOMBIE_LORD_CHESTPLATE=155,1,193 ZOMBIE_LORD_LEGGINGS=155,1,193 " +
            "ZOMBIE_SOLDIER_BOOTS=208,127,0 ZOMBIE_SOLDIER_CHESTPLATE=208,127,0 " +
            "ZOMBIE_SOLDIER_HELMET=208,127,0 ZOMBIE_SOLDIER_LEGGINGS=208,127,0 ";
    private static final Map<String, Integer> DEFAULT_COLOR = new HashMap<>();

    static {
        for (String entry : DEFAULT_ARMOR_COLORS.trim().split(" +")) {
            int eq = entry.indexOf('=');
            String[] rgb = entry.substring(eq + 1).split(",");
            DEFAULT_COLOR.put(entry.substring(0, eq), (Integer.parseInt(rgb[0]) << 16)
                    | (Integer.parseInt(rgb[1]) << 8) | Integer.parseInt(rgb[2]));
        }
    }

    static boolean isRareColor(String tag, String color) {
        if (COLOR_IGNORE_TAGS.contains(tag)) {
            return false;
        }
        Integer expected = DEFAULT_COLOR.get(tag);
        Integer actual = parseRgb(color);
        return expected != null && actual != null && !expected.equals(actual);
    }

    private static Integer parseRgb(String raw) {
        String text = raw.trim();
        try {
            long n = Long.parseLong(text);
            if (n >= 0 && n <= 0xFFFFFF) {
                return (int) n;
            }
        } catch (NumberFormatException e) {
        }
        String[] parts = text.split(text.indexOf(':') >= 0 ? ":" : ",", -1);
        if (parts.length != 3) {
            return null;
        }
        int[] rgb = new int[3];
        for (int i = 0; i < 3; i++) {
            String part = parts[i].trim();
            if (!part.matches("\\+?[0-9]+")) {
                return null;
            }
            try {
                rgb[i] = Integer.parseInt(part);
            } catch (NumberFormatException e) {
                return null;
            }
            if (rgb[i] > 255) {
                return null;
            }
        }
        return (rgb[0] << 16) | (rgb[1] << 8) | rgb[2];
    }

    static final Set<String> MIDAS_TAGS = Set.of("MIDAS_STAFF", "MIDAS_SWORD", "STARRED_MIDAS_STAFF",
            "STARRED_MIDAS_SWORD");
    static final Set<String> WITHER_SCROLL_ITEMS = Set.of("HYPERION", "VALKYRIE", "ASTRAEA", "SCYLLA",
            "NECRON_BLADE");
    static final Set<String> FROG_SCROLL_ITEMS = Set.of("CANOPY_BOOTS", "FIG_BOOTS", "HELIX_ARMOR_BOOTS");
    static final String[] WITHER_SCROLLS = {"IMPLOSION_SCROLL", "SHADOW_WARP_SCROLL", "WITHER_SHIELD_SCROLL"};
    static final Set<String> FRAGMENT_BOW_IDS = Set.of("BONE_BOOMERANG", "ITEM_SPIRIT_BOW", "LAST_BREATH",
            "SPIDER_QUEENS_STINGER", "VENOMS_TOUCH");

    static final Set<String> RUNE_KEYS = new HashSet<>(Set.of("RUNE_MUSIC", "RUNE_MEOW_MUSIC", "RUNE_DRAGON",
            "RUNE_TIDAL", "RUNE_GRAND_SEARING", "RUNE_ENCHANT", "RUNE_BARK_TUNES", "RUNE_SMITTEN",
            "RUNE_ICE_SKATES", "RUNE_SPELLBOUND", "RUNE_GRAND_FREEZING", "RUNE_PRIMAL_FEAR",
            "RUNE_RAINY_DAY"));

    static final Set<String> SINGLE_RUNES = Set.of("RUNE_GOLDEN_CARPET", "RUNE_BARK_TUNES", "RUNE_SMITTEN",
            "RUNE_ICE_SKATES", "RUNE_MEOW_MUSIC", "RUNE_PRIMAL_FEAR", "RUNE_GRAND_FREEZING", "RUNE_SPELLBOUND",
            "RUNE_GRAND_SEARING");

    static long enchantNaturalMax(String key) {
        return switch (key) {
            case "infinite_quiver", "feather_falling" -> 10;
            case "looting_new", "blast_protection", "fire_protection", "projectile_protection" -> 6;
            case "smoldering", "dragon_hunter", "magmarizer", "growth", "protection", "sharpness", "power",
                    "critical", "giant_killer", "ender_slayer", "lethality", "venomous", "execute", "vampirism",
                    "angler", "piscary", "lure", "caster", "frail", "spiked_hook", "harvesting", "prosecute",
                    "cubism", "smite", "bane_of_arthropods", "luck", "magnet", "thunderlord", "titan_killer",
                    "cleave", "impaling", "butcher" -> 5;
            case "first_strike", "triple_strike", "experience" -> 4;
            case "syphon", "life_steal", "scavenger", "fortune", "chance", "snipe" -> 3;
            default -> 0;
        };
    }
}
