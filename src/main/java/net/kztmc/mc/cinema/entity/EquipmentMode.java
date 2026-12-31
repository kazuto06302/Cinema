package net.kztmc.mc.cinema.entity;

public enum EquipmentMode {
    FULL,     // Main hand, off hand, head, chest, legs, feet
    ANIMAL,   // Chest slot: armor, carpet or harness. Legs slot: saddle
    MAIN,     // Main hand only, where the item is the content (falling block, item frame)
    NONE
}