-- Power Pitch: the two tables an online match needs. Nothing else.
-- Points: win +25, loss -15, draw 0. A player never drops below zero.

create table if not exists player (
  device_id   text primary key,              -- the phone's own random id, made once at first launch
  name        text not null default '',
  points      integer not null default 0 check (points >= 0),
  wins        integer not null default 0,
  losses      integer not null default 0,
  draws       integer not null default 0,
  played      integer not null default 0,
  created_at  timestamptz not null default now(),
  updated_at  timestamptz not null default now()
);

create table if not exists match (
  id           bigserial primary key,
  room_code    text not null unique,         -- one room can be counted exactly once
  host_device  text not null,
  guest_device text not null,
  goals_host   integer not null,
  goals_guest  integer not null,
  points_host  integer not null,
  points_guest integer not null,
  created_at   timestamptz not null default now()
);

create index if not exists player_points_idx on player (points desc, wins desc);
