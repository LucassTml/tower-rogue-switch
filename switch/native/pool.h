#pragma once
#include <functional>

/// Does pieces 0 to n - 1 of a job on several processor cores; returns when all are done. Only for the game's thread.
/// The pieces must not touch Java objects other than reading and writing arrays that the caller keeps alive.
void inParallel(int n, const std::function<void(int)> &piece);

/// Before the program ends.
void endHelpers();

/// What a thread does decides how soon it gets the processor when several want it.
enum class Role { Sound, Game, Helper, Collector, Background, Presenter };
void threadRole(Role role);
