package me.gb2022.mcupdater;

import java.util.Map;

public interface ProductInfo {
    String VERSION = "4.0.0-snapshot-1 [beta-20261202]";
    String ANSI_RESET = "\u001B[0m";
    Map<String, String> ANSI_STYLES = Map.ofEntries(
            Map.entry("black", "30"), Map.entry("red", "31"),
            Map.entry("green", "32"), Map.entry("dark_yellow", "33"),
            Map.entry("blue", "34"), Map.entry("dark_magenta", "35"),
            Map.entry("cyan", "36"), Map.entry("white", "37"),
            Map.entry("gray", "90"), Map.entry("bright_red", "91"),
            Map.entry("bright_green", "92"), Map.entry("yellow", "93"),
            Map.entry("bright_blue", "94"), Map.entry("magenta", "95"),
            Map.entry("bright_cyan", "96"), Map.entry("br_white", "97"),
            Map.entry("bold", "1"), Map.entry("dim", "2"),
            Map.entry("underline", "4"), Map.entry("reset", "0")
    );

    static String ansi(String text) {
        for (var style : ANSI_STYLES.entrySet()) {
            text = text.replace("{" + style.getKey() + "}", "\u001B[" + style.getValue() + "m");
        }
        if (text.isEmpty()) {
            return text;
        }
        text = text.replace("\r\n", "\n").replace('\r', '\n');
        var result = text.replace("\n", ANSI_RESET + "\n");
        return text.endsWith("\n") ? result : result + ANSI_RESET;
    }

    static String credits() {
        return ansi("""
                {yellow}=====================================================================
                  {yellow}Program          {white}GrassBlock2022     {yellow}Test Support  {white}TWSFTS_07007
                  {yellow}UI Design&Check  {white}GrassBlock2022     {yellow}              {white}PowerfulPlayer
                  {yellow}                 {white}tuboshu2020        {yellow}              {white}tuboshu2020
                  {yellow}                 {white}CubeVlmu           {yellow}              {white}L_Mian
                  {yellow}Special thanks   {white}Project 'MCPatch'
                  {yellow}                 {white}'A.T.Craft' server
                
                  Artifact by Starfish-Lab, Opensource project.
                {yellow}=====================================================================
                """);
    }


    static String logo(String artifact) {
        return ansi("""
                {cyan}{bold}  __  __   ____  _   _             _         _             \s
                {cyan}{bold} |  \\/  | / ___|| | | | _ __    __| |  __ _ | |_  ___  _ __\s
                {cyan}{bold} | |\\/| || |    | | | || '_ \\  / _` | / _` || __|/ _ \\| '__|
                {cyan}{bold} | |  | || |___ | |_| || |_) || (_| || (_| || |_|  __/| |  \s
                {cyan}{bold} |_|  |_| \\____| \\___/ | .__/  \\__,_| \\__,_| \\__|\\___||_|  \s
                {cyan}{bold}                                |_|                                 \s
                  MCUpdater-%s v%s
                """.formatted(artifact, VERSION)) + "\n" + credits();
    }
}
