package com.jeps.modules.battle.service;

public final class BattleStatus {
    private BattleStatus() {}

    public static final class Room {
        private Room() {}
        public static final String WAITING = "WAITING";
        public static final String READY = "READY";
        public static final String IN_PROGRESS = "IN_PROGRESS";
        public static final String FINISHED = "FINISHED";
        public static final String CANCELLED = "CANCELLED";
    }

    public static final class Match {
        private Match() {}
        public static final String PREPARING = "PREPARING";
        public static final String IN_PROGRESS = "IN_PROGRESS";
        public static final String FINISHED = "FINISHED";
        public static final String CANCELLED = "CANCELLED";
        public static final String ABORTED = "ABORTED";
    }

    public static final class Player {
        private Player() {}
        public static final String ACTIVE = "ACTIVE";
        public static final String FINISHED = "FINISHED";
        public static final String DISCONNECTED = "DISCONNECTED";
        public static final String FORFEIT = "FORFEIT";
    }

    public static final class RoomPlayer {
        private RoomPlayer() {}
        public static final String JOINED = "JOINED";
        public static final String READY = "READY";
        public static final String LEFT = "LEFT";
        public static final String DISCONNECTED = "DISCONNECTED";
    }
}
