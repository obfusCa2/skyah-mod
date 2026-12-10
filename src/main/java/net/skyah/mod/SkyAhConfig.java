package net.skyah.mod;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class SkyAhConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    public static final String DEFAULT_URL = "wss://skyah.net/item-api/ws/v1/flips";

    private static Path configPath() {
        return FabricLoader.getInstance().getConfigDir().resolve("skyah.json");
    }

    static final int CURRENT_VERSION = 5;

    public int configVersion = 0;
    public String wsUrl = DEFAULT_URL;
    public String apiKey = "";
    public boolean enabled = true;
    public long minProfit = 1_000_000L;
    public double minPct = 5;
    public long maxPrice = 0;

    public boolean maxPriceFromPurse = false;

    public long maxSellTimeS = 0;

    public double minSalesPerDay = 0;
    public String whitelist = "";
    public String blacklist = "";
    public boolean sound = true;

    public long soundMinProfit = 10_000_000L;
    public String soundName = "NOTE_BLOCK_PLING";

    public boolean screenAlert = false;

    public long screenAlertMinProfit = 10_000_000L;

    public boolean holdMode = false;

    public int holdAfterMs = 300;

    public int holdDelayMs = 300;

    public Map<String, PanelLayout.Place> panels = new LinkedHashMap<>();

    public Double panelScale = null;

    public String chatStyle = null;

    public String clickAction = "run";
    public boolean showBin = true;
    public boolean showAuctions = true;
    public boolean showReplay = false;

    public String floorFilter = "all";

    public boolean showPrice = true;
    public boolean showTarget = true;
    public boolean showProfit = true;
    public boolean showPct = true;
    public boolean showFee = false;
    public boolean showFloor = true;
    public boolean showVolume = true;
    public boolean showSellTime = false;

    public boolean useRealProfit = true;

    public List<ColorRule> colorRules = ColorRule.defaults();

    public List<SkyAhProfile> profiles = new ArrayList<>();
    public String activeProfile = "";

    public boolean buyOverlay = false;

    public String buyOverlayMode = "";

    public boolean relistPanel = true;

    public boolean undercutCheck = true;

    public boolean valueTooltip = true;

    public boolean valueBreakdown = false;

    public boolean valueImproveReports = false;

    public boolean sessionHud = false;

    public boolean priceTooltips = true;

    public boolean latencyTelemetry = false;

    public boolean debugMode = false;

    public boolean dealChart = true;

    public boolean darkChartGui = true;

    boolean isPanelShown(String id) {
        if (PanelLayout.SESSION.equals(id)) {
            return sessionHud;
        }
        if (PanelLayout.RELIST.equals(id)) {
            return relistPanel;
        }
        return PanelLayout.get(panels, id).shown;
    }

    void setPanelShown(String id, boolean shown) {
        if (PanelLayout.SESSION.equals(id)) {
            sessionHud = shown;
        } else if (PanelLayout.RELIST.equals(id)) {
            relistPanel = shown;
        }
        if (panels == null) {
            panels = new LinkedHashMap<>();
        }
        PanelLayout.edit(panels, id).shown = shown;
    }

    String effectiveBuyOverlayMode() {
        if ("off".equals(buyOverlayMode) || "bed".equals(buyOverlayMode) || "all".equals(buyOverlayMode)) {
            return buyOverlayMode;
        }
        return buyOverlay ? "all" : "off";
    }

    void setBuyOverlayMode(String mode) {
        String norm = ("bed".equals(mode) || "all".equals(mode)) ? mode : "off";
        this.buyOverlayMode = norm;
        this.buyOverlay = !"off".equals(norm);
    }

    public String effectiveUrl() {
        return wsUrl == null || wsUrl.isBlank() ? DEFAULT_URL : wsUrl.trim();
    }

    public boolean hasKey() {
        return apiKey != null && !apiKey.isBlank();
    }

    public void applyRecommended() {
        SkyAhConfig d = new SkyAhConfig();
        minProfit = d.minProfit;
        minPct = d.minPct;
        maxPrice = d.maxPrice;
        maxPriceFromPurse = d.maxPriceFromPurse;
        minSalesPerDay = d.minSalesPerDay;
        maxSellTimeS = d.maxSellTimeS;
        showVolume = d.showVolume;
        showSellTime = d.showSellTime;
        floorFilter = d.floorFilter;
        showBin = d.showBin;
        showAuctions = d.showAuctions;
        useRealProfit = d.useRealProfit;
        showPrice = d.showPrice;
        showTarget = d.showTarget;
        showProfit = d.showProfit;
        showPct = d.showPct;
        showFee = d.showFee;
        showFloor = d.showFloor;
        showReplay = d.showReplay;
        clickAction = d.clickAction;
        sound = d.sound;
        soundMinProfit = d.soundMinProfit;
        colorRules = ColorRule.defaults();
        activeProfile = "";
    }

    void migrate() {
        if (configVersion >= CURRENT_VERSION) {
            return;
        }
        if (configVersion < 2) {
            if (colorRules != null && colorRules.size() == 3
                    && isRule(colorRules.get(0), 50_000_000L, 200)
                    && isRule(colorRules.get(1), 10_000_000L, 100)
                    && isRule(colorRules.get(2), 1_000_000L, 50)) {
                for (ColorRule r : colorRules) {
                    r.minPct = 0;
                }
                SkyAhLog.add("config: old color rules migrated (percent condition removed)");
            }
            soundMinProfit = 0L;
        }
        if (configVersion < 3) {
            floorFilter = "all";
            minSalesPerDay = 0;
            useRealProfit = true;
            SkyAhLog.add("config: floor, sales per day and profit mode reset (no longer in the menu)");
        }
        if (configVersion < 4) {
            valueBreakdown = false;
            SkyAhLog.add("config: compact SkyAH value tooltip enabled (hold Shift for breakdown)");
        }
        if (configVersion < 5) {
            darkChartGui = true;
            SkyAhLog.add("config: dark chart GUI enabled by default");
        }
        if (panels != null) {
            PanelLayout.Place sp = panels.get(PanelLayout.SESSION);
            if (sp != null) {
                sp.shown = sessionHud;
            }
            PanelLayout.Place rp = panels.get(PanelLayout.RELIST);
            if (rp != null) {
                rp.shown = relistPanel;
            }
        }
        configVersion = CURRENT_VERSION;
    }

    private static boolean isRule(ColorRule r, long profit, double pct) {
        return r != null && r.minProfit == profit && r.minPct == pct;
    }

    static boolean fresh = false;

    public static SkyAhConfig load() {
        Path path = configPath();
        boolean existed = Files.exists(path);
        try {
            if (existed) {
                SkyAhConfig cfg = GSON.fromJson(Files.readString(path), SkyAhConfig.class);
                if (cfg != null) {
                    if (cfg.wsUrl == null || cfg.wsUrl.isBlank()) {
                        cfg.wsUrl = DEFAULT_URL;
                    }
                    if (cfg.colorRules == null || cfg.colorRules.isEmpty()) {
                        cfg.colorRules = ColorRule.defaults();
                    }
                    cfg.colorRules = new ArrayList<>(cfg.colorRules);
                    if (cfg.profiles == null) {
                        cfg.profiles = new ArrayList<>();
                    }
                    if (cfg.activeProfile == null) {
                        cfg.activeProfile = "";
                    }
                    if (cfg.whitelist == null) {
                        cfg.whitelist = "";
                    }
                    if (cfg.blacklist == null) {
                        cfg.blacklist = "";
                    }
                    boolean oldScale = cfg.panelScale != null;
                    cfg.panels = PanelLayout.migrate(cfg.panels, cfg.panelScale);
                    cfg.panelScale = null;
                    if (oldScale) {
                        SkyAhLog.add("config: panel scale moved into the deal panel's settings");
                    }
                    int before = cfg.configVersion;
                    cfg.migrate();
                    if (before != cfg.configVersion || oldScale) {
                        cfg.save();
                    }
                    SkyAhLog.add("config loaded: key "
                            + (cfg.apiKey == null ? 0 : cfg.apiKey.trim().length()) + " chars");
                    return cfg;
                }
            }
        } catch (Exception ignored) {
        }
        SkyAhConfig cfg = new SkyAhConfig();
        cfg.configVersion = CURRENT_VERSION;
        if (!existed) {
            fresh = true;
            cfg.chatStyle = DealLine.initialStyle(false);
            SkyAhLog.add("config: first start, classic chat line");
        }
        cfg.save();
        return cfg;
    }

    public void save() {
        try {
            Path path = configPath();
            Files.createDirectories(path.getParent());
            Files.writeString(path, GSON.toJson(this));
        } catch (Exception e) {
            SkyAhLog.add("config save failed: " + e.getClass().getSimpleName()
                    + (e.getMessage() == null ? "" : " " + e.getMessage()));
        }
    }
}
