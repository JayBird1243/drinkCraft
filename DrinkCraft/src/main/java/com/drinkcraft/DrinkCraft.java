package com.drinkcraft;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.List;
import java.util.Locale;

public final class DrinkCraft extends JavaPlugin implements TabCompleter {

    private static final List<String> SUBCOMMANDS =
            List.of("spin", "skip", "stop", "auto", "scores", "reset", "tasks", "reload");

    private GameManager game;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        game = new GameManager(this);
        game.loadConfig();
        game.setupScoreboard();
        getServer().getPluginManager().registerEvents(new TaskListener(game), this);
        var cmd = getCommand("drink");
        if (cmd != null) cmd.setTabCompleter(this);
        getLogger().info("DrinkCraft ready - /drink spin to start. Drink responsibly!");
    }

    @Override
    public void onDisable() {
        if (game != null) game.shutdown();
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command,
                             String label, String [] args) {
        String sub = args.length == 0 ? "help" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "spin" -> {
                String err = game.spin();
                if (err != null) sender.sendMessage(Component.text(err, NamedTextColor.RED));
            }
            case "skip" -> {
                // Cancel current round (no drinks) and spin a new one
                game.stop();
                String err = game.spin();
                if (err != null) sender.sendMessage(Component.text(err, NamedTextColor.RED));
            }
            case "stop" -> {
                if (!game.stop()) sender.sendMessage(Component.text("No round is running.", NamedTextColor.GRAY));
            }
            case "auto" -> {
                if (args.length < 2) {
                    sender.sendMessage(Component.text("Usage: /drink auto <minutes|off>", NamedTextColor.RED));
                    return true;
                }
                if (args[1].equalsIgnoreCase("off")) {
                    game.setAutoSpin(0, true);
                } else {
                    try {
                        int mins = Integer.parseInt(args[1]);
                        if (mins < 1) throw new NumberFormatException();
                        game.setAutoSpin(mins, true);
                    } catch (NumberFormatException e) {
                        sender.sendMessage(Component.text("Minutes must be a whole number 1 or higher.", NamedTextColor.RED));
                    }
                }
            }
            case "scores" -> game.sendScores(sender);
            case "reset" -> game.resetScores();
            case "tasks" -> {
                sender.sendMessage(Component.text("Task pool (" + game.getPool().size() + "):", NamedTextColor.GOLD));
                for (Task t : game.getPool()) {
                    sender.sendMessage(Component.text(" - " + t.name(), NamedTextColor.YELLOW));
                }
            }
            case "reload" -> {
                game.stop();
                game.loadConfig();
                sender.sendMessage(Component.text("Config reloaded: " + game.getPool().size() + " tasks.", NamedTextColor.GREEN));
            }
            default -> {
                sender.sendMessage(Component.text("DrinkCraft commands:", NamedTextColor.GOLD));
                sender.sendMessage(Component.text(" /drink spin - spin a new task", NamedTextColor.YELLOW));
                sender.sendMessage(Component.text(" /drink skip - cancel this task and spin again", NamedTextColor.YELLOW));
                sender.sendMessage(Component.text(" /drink stop - cancel the round (no drinks)", NamedTextColor.YELLOW));
                sender.sendMessage(Component.text(" /drink auto <minutes|off> - auto-spin", NamedTextColor.YELLOW));
                sender.sendMessage(Component.text(" /drink scores | reset | tasks | reload", NamedTextColor.YELLOW));
            }
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command,
                                      String alias, String [] args) {
        if (args.length == 1) {
            String p = args[0].toLowerCase(Locale.ROOT);
            return SUBCOMMANDS.stream().filter(s -> s.startsWith(p)).toList();
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("auto")) {
            return List.of("off", "5", "10", "15");
        }
        return List.of();
    }
}
