package com.valhelsia.pregen;

import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

/** A deliberately gentle chunk pre-generator. Progress is kept in config.yml-style data. */
public final class PregenPlugin extends JavaPlugin {
    private String worldName;   // null = no job
    private int centreX, centreZ, radius; // in chunks
    private long next;          // next chunk to request
    private int busy;           // requests not finished yet
    private int job;            // changes on start and stop, so old requests are ignored
    private boolean paused;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        var saved = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(file());
        worldName = saved.getString("world");
        centreX = saved.getInt("x");
        centreZ = saved.getInt("z");
        radius = saved.getInt("radius");
        next = saved.getLong("next");
        paused = true; // after a restart, an admin has to type /pregen continue
        getServer().getScheduler().runTaskTimer(this, this::tick, 20L, 1L);
    }

    @Override
    public void onDisable() {
        save();
    }

    private java.io.File file() {
        return new java.io.File(getDataFolder(), "progress.yml");
    }

    private long total() {
        long side = radius * 2L + 1;
        return side * side;
    }

    private void tick() {
        if (worldName == null || paused) return;
        World world = getServer().getWorld(worldName);
        if (world == null) return;
        if (getServer().getAverageTickTime() > getConfig().getDouble("pause-above-mspt", 45)) return;
        if (getServer().getOnlinePlayers().size() > getConfig().getInt("pause-above-players", 5)) return;

        int limit = Math.max(1, Math.min(8, getConfig().getInt("chunks-at-once", 6)));
        long side = radius * 2L + 1;
        while (busy < limit && next < total()) {
            int x = centreX - radius + (int) (next % side);
            int z = centreZ - radius + (int) (next / side);
            next++;
            busy++;
            int mine = job;
            world.getChunkAtAsync(x, z, true).whenComplete((chunk, error) ->
                    getServer().getScheduler().runTask(this, () -> {
                        if (mine == job) busy--;
                        if (error != null) getLogger().warning("Chunk " + x + "," + z + " failed: " + error.getMessage());
                    }));
            if (next % 500 == 0) {
                save();
                getLogger().info(status());
            }
        }
        if (next >= total() && busy == 0) {
            getLogger().info("Pre-generation of " + worldName + " is finished.");
            worldName = null;
            save();
        }
    }

    private String status() {
        if (worldName == null) return "No job.";
        return worldName + ": " + next + " / " + total() + " chunks (" + (next * 100 / total()) + "%)"
                + (paused ? ", paused" : "");
    }

    private void save() {
        var out = new org.bukkit.configuration.file.YamlConfiguration();
        out.set("world", worldName);
        out.set("x", centreX);
        out.set("z", centreZ);
        out.set("radius", radius);
        // requests still in flight are done again after a restart
        out.set("next", Math.max(0, next - busy));
        try {
            out.save(file());
        } catch (java.io.IOException ex) {
            getLogger().warning("Could not save progress: " + ex.getMessage());
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String action = args.length > 0 ? args[0].toLowerCase(java.util.Locale.ROOT) : "";
        switch (action) {
            case "start" -> {
                int blocks;
                try {
                    blocks = Integer.parseInt(args[1]);
                } catch (RuntimeException ex) {
                    return false;
                }
                if (blocks < 16 || blocks > getConfig().getInt("max-radius", 5000)) {
                    sender.sendMessage("Radius must be from 16 to " + getConfig().getInt("max-radius", 5000) + " blocks.");
                    return true;
                }
                World world = sender instanceof Player p ? p.getWorld() : getServer().getWorlds().get(0);
                worldName = world.getName();
                centreX = world.getSpawnLocation().getBlockX() >> 4;
                centreZ = world.getSpawnLocation().getBlockZ() >> 4;
                radius = (blocks + 15) / 16;
                next = 0;
                busy = 0;
                job++;
                paused = false;
            }
            case "pause" -> paused = true;
            case "continue" -> paused = false;
            case "stop" -> {
                worldName = null;
                busy = 0;
                job++;
            }
            case "status" -> {
            }
            default -> {
                return false;
            }
        }
        save();
        sender.sendMessage(status());
        return true;
    }
}
