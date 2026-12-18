package com.minecwork.threebody;

import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.HashMap;
import java.util.Map;
import java.util.Locale;
import java.util.Random;
import java.util.UUID;

public final class ThreeBodyPlugin extends JavaPlugin implements Listener, CommandExecutor {
    private final Map<UUID, Simulation> simulations = new HashMap<>();

    @Override public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        PluginCommand command = getCommand("threebody");
        if (command == null) {
            getLogger().severe("Command 'threebody' is missing from plugin.yml.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        command.setExecutor(this);
    }

    @Override public void onDisable() {
        for (Simulation simulation : simulations.values()) simulation.task.cancel();
        simulations.clear();
    }

    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("This command can only be used by a player.");
            return true;
        }
        if (!player.hasPermission("threebody.use")) {
            player.sendMessage("§c你没有权限使用三体模拟。");
            return true;
        }
        if (args.length == 0 || args[0].equalsIgnoreCase("help")) {
            player.sendMessage("§6/threebody <figure8|random> [public|private]");
            player.sendMessage("§6/threebody <public|private|stop|status>");
            player.sendMessage("§7默认仅自己可见；public/private 可随时切换可见性。");
            return true;
        }
        String action = args[0].toLowerCase(Locale.ROOT);
        Simulation current = simulations.get(player.getUniqueId());
        if (action.equals("public") || action.equals("private")) {
            if (current == null) {
                player.sendMessage("§e你当前没有运行中的模拟。");
            } else {
                current.visibleToOthers = action.equals("public");
                player.sendMessage(current.visibleToOthers ? "§a模拟现在对附近玩家可见。" : "§a模拟现在仅自己可见。");
            }
            return true;
        }
        if (action.equals("stop")) {
            Simulation old = simulations.remove(player.getUniqueId());
            if (old == null) player.sendMessage("§e你当前没有运行中的模拟。");
            else { old.task.cancel(); player.sendMessage("§a三体模拟已停止。"); }
            return true;
        }
        if (action.equals("status")) {
            if (current == null) player.sendMessage("§e你当前没有运行中的模拟。");
            else player.sendMessage(current.visibleToOthers ? "§a二维三体模拟正在运行，对附近玩家可见。" : "§a二维三体模拟正在运行，仅自己可见。");
            return true;
        }
        if (!action.equals("figure8") && !action.equals("random")) {
            player.sendMessage("§c用法: /threebody <figure8|random> [public|private]");
            return true;
        }
        Simulation prior = simulations.remove(player.getUniqueId());
        if (prior != null) prior.task.cancel();
        boolean visibleToOthers = args.length > 1 && args[1].equalsIgnoreCase("public");
        Simulation simulation = new Simulation(player, action.equals("figure8"), visibleToOthers);
        simulation.task = Bukkit.getScheduler().runTaskTimer(this, simulation, 1L, 1L);
        simulations.put(player.getUniqueId(), simulation);
        player.sendMessage("§a已在当前位置启动二维三体模拟（" + (action.equals("figure8") ? "8字形" : "随机") + "）。" + (visibleToOthers ? "§e附近玩家可见。" : "§7仅自己可见。"));
        return true;
    }

    @EventHandler public void onQuit(PlayerQuitEvent event) { stop(event.getPlayer()); }
    @EventHandler public void onWorldChange(PlayerChangedWorldEvent event) { stop(event.getPlayer()); }
    private void stop(Player player) {
        Simulation simulation = simulations.remove(player.getUniqueId());
        if (simulation != null) simulation.task.cancel();
    }

    private final class Simulation implements Runnable {
        private static final double G = 1.0, SOFTENING_SQ = 0.0004, DT = 0.0025, TIME_SCALE = 0.45;
        private static final double DISPLAY_SCALE = 2.2;
        private static final double MAX_RADIUS = 28.0;
        private final UUID playerId;
        private final World world;
        private final double originX, originY, originZ;
        private final Body[] bodies = {new Body(), new Body(), new Body()};
        private final Random random = new Random();
        private boolean visibleToOthers;
        private final Particle.DustOptions[] colors = {
                new Particle.DustOptions(Color.fromRGB(255, 75, 75), 1.25f),
                new Particle.DustOptions(Color.fromRGB(80, 240, 125), 1.25f),
                new Particle.DustOptions(Color.fromRGB(85, 155, 255), 1.25f)};
        private BukkitTask task;
        private double accumulator;
        private int frame;

        Simulation(Player player, boolean figure8, boolean visibleToOthers) {
            playerId = player.getUniqueId();
            this.visibleToOthers = visibleToOthers;
            Location at = player.getLocation();
            world = at.getWorld(); originX = at.getX(); originY = at.getY() + 1.8; originZ = at.getZ();
            if (figure8) {
                set(0, 0.97000436, -0.24308753, 0.4662036850, 0.4323657300);
                set(1, -0.97000436, 0.24308753, 0.4662036850, 0.4323657300);
                set(2, 0, 0, -0.93240737, -0.86473146);
            } else createRandom();
            accelerations();
        }
        private void set(int i, double x, double z, double vx, double vz) {
            Body b = bodies[i]; b.x=x; b.z=z; b.vx=vx; b.vz=vz;
        }
        private void createRandom() {
            // Reject tightly clustered samples before moving them to the centre of mass.
            boolean separated = false;
            for (int attempt = 0; attempt < 100 && !separated; attempt++) {
                for (Body b : bodies) {
                    b.x = random.nextDouble() * 1.8 - 0.9;
                    b.z = random.nextDouble() * 1.8 - 0.9;
                    b.vx = random.nextDouble() * 0.35 - 0.175;
                    b.vz = random.nextDouble() * 0.35 - 0.175;
                }
                separated = true;
                for (int i = 0; i < 3 && separated; i++) for (int j = i + 1; j < 3; j++) {
                    double dx = bodies[i].x - bodies[j].x;
                    double dz = bodies[i].z - bodies[j].z;
                    if (dx * dx + dz * dz < 0.36) { separated = false; break; }
                }
            }
            double cx = 0, cz = 0, vx = 0, vz = 0;
            for (Body b : bodies) { cx += b.x / 3; cz += b.z / 3; vx += b.vx / 3; vz += b.vz / 3; }
            for (Body b : bodies) { b.x -= cx; b.z -= cz; b.vx -= vx; b.vz -= vz; }
        }
        @Override public void run() {
            Player player = Bukkit.getPlayer(playerId);
            if (player == null || !player.isOnline() || player.getWorld() != world) { stop(playerId); return; }
            accumulator += DT * TIME_SCALE;
            int steps=0;
            while (accumulator>=DT && steps++<8) { step(DT); accumulator-=DT; }
            if (steps>=8) accumulator=0;
            if ((frame++ & 1)==0) render(player);
        }
        private void step(double dt) {
            double[] ax=new double[3], az=new double[3];
            for (int i=0;i<3;i++) { ax[i]=bodies[i].ax; az[i]=bodies[i].az; bodies[i].x+=bodies[i].vx*dt+0.5*ax[i]*dt*dt; bodies[i].z+=bodies[i].vz*dt+0.5*az[i]*dt*dt; }
            accelerations();
            for (int i=0;i<3;i++) { bodies[i].vx+=0.5*(ax[i]+bodies[i].ax)*dt; bodies[i].vz+=0.5*(az[i]+bodies[i].az)*dt; }
        }
        private void accelerations() {
            for (Body b:bodies) { b.ax=0; b.az=0; }
            for (int i=0;i<3;i++) for (int j=i+1;j<3;j++) {
                Body a=bodies[i],b=bodies[j]; double dx=b.x-a.x,dz=b.z-a.z;
                double inv=1.0/Math.sqrt(dx*dx+dz*dz+SOFTENING_SQ), inv3=inv*inv*inv;
                a.ax+=G*dx*inv3; a.az+=G*dz*inv3; b.ax-=G*dx*inv3; b.az-=G*dz*inv3;
            }
        }
        private void render(Player player) {
            double maxSq=MAX_RADIUS*MAX_RADIUS;
            for (int i=0;i<3;i++) {
                Body b=bodies[i]; double x=b.x*DISPLAY_SCALE,z=b.z*DISPLAY_SCALE;
                if (x*x+z*z>maxSq || !Double.isFinite(x) || !Double.isFinite(z)) continue;
                Location point=new Location(world,originX+x,originY,originZ+z);
                if (player.getLocation().distanceSquared(point)>maxSq) continue;
                spawn(player, point, colors[i]);
                for (int t=1;t<=5;t++) {
                    double trailX=(b.x-b.vx*DT*t*3)*DISPLAY_SCALE;
                    double trailZ=(b.z-b.vz*DT*t*3)*DISPLAY_SCALE;
                    if (trailX*trailX+trailZ*trailZ<=maxSq)
                        spawn(player, new Location(world,originX+trailX,originY,originZ+trailZ), colors[i]);
                }
            }
        }
        private void spawn(Player viewer, Location location, Particle.DustOptions dust) {
            if (visibleToOthers) world.spawnParticle(Particle.REDSTONE, location, 1, 0, 0, 0, 0, dust);
            else viewer.spawnParticle(Particle.REDSTONE, location, 1, 0, 0, 0, 0, dust);
        }
        private void stop(UUID id) { Simulation current=simulations.remove(id); if (current!=null) current.task.cancel(); }
    }
    private static final class Body { double x,z,vx,vz,ax,az; }
}
