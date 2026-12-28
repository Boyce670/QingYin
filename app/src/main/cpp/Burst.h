#pragma once

#include <vector>

namespace burst {
struct Image { const unsigned char* data; int width,height,stride; };
struct Shift { float x,y; bool valid; };

// Input position = reference position + shift, in input pixels.
Shift align(Image reference, Image other);
bool canResolve(const std::vector<Shift>& shifts);
// dst always points at row zero. SR maps pixel centers via (x + .5) / 2 - .5.
void render(const std::vector<Image>& frames,const std::vector<Shift>& shifts,bool superRes,
            unsigned char* dst,int stride,int y0,int y1);
}
