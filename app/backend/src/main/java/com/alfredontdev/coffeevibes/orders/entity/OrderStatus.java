package com.alfredontdev.coffeevibes.orders.entity;

/** Declaration order is the lifecycle: the service compares ordinals. CANCELLED stays last. */
public enum OrderStatus { PENDING, PAID, PREPARING, READY, DELIVERED, CANCELLED }
