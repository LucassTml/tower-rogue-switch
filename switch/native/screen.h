#pragma once
#include <cstdint>

/// Takes over the screen; false if that is not possible, then somebody else has to show the pictures.
bool screenOpen(int w, int h);

/// Waits until the screen can take another picture.
void screenWait();

/// Hands over a picture. Only after screenWait; the pixels may change again when it returns.
void screenShow(const uint32_t *pixels);
