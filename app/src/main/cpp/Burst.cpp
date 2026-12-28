#include "Burst.h"
#include <algorithm>
#include <array>
#include <cmath>
#include <cstddef>

namespace burst {
namespace {
using Byte = unsigned char;
const Byte* pixel(Image im, int x, int y) {
    return im.data + std::ptrdiff_t(y) * im.stride + 4 * x;
}

float gray(Image im, int x, int y) {
    const Byte* p = pixel(im, x, y);
    return (p[0] + 2 * p[1] + p[2]) * .25f;
}

// Sample a sparse pyramid directly, with at most 16 taps per cell.
float cell(Image im, int x, int y, int size) {
    const int step = std::max(1, size / 4);
    float sum = 0;
    for (int j = 0; j < size; j += step)
        for (int i = 0; i < size; i += step)
            sum += gray(im, x+i, y+j);
    return sum * (step * step) / (size * size);
}

float sample(Image im, float x, float y) {
    int i = int(x), j = int(y);
    float u = x-i, v = y-j;
    // Suppress aliases with a [1 2 1] low pass before tracking. Fuse the
    // blur with bilinear interpolation to avoid storing full-size planes.
    auto row = [&](int r) {
        return (1-u)*gray(im,i-1,r)+(2-u)*gray(im,i,r)
             + (1+u)*gray(im,i+1,r)+u*gray(im,i+2,r);
    };
    return ((1-v)*row(j-1)+(2-v)*row(j)+(1+v)*row(j+1)+v*row(j+2)) / 16;
}

// Symmetric Lucas-Kanade: interpolate both frames equally so that noise
// and interpolation blur don't preferentially pull one towards an integer.
Shift refine(Image a, Image b, int dx, int dy) {
    const int w = a.width, h = a.height;
    const int sx = std::max(1, w/96), sy = std::max(1, h/96);
    float u = 0, v = 0;
    for (int iter = 0; iter < 5; ++iter) {
        double xx=0, xy=0, yy=0, xe=0, ye=0;
        for (int y=3+std::max(0,-dy); y<h-3-std::max(0,dy); y+=sy)
            for (int x=3+std::max(0,-dx); x<w-3-std::max(0,dx); x+=sx) {
                float ax=x-u*.5f, ay=y-v*.5f, bx=x+dx+u*.5f, by=y+dy+v*.5f;
                float e = sample(a,ax,ay) - sample(b,bx,by);
                auto both = [&](int i, int j) {
                    return sample(a,ax+i,ay+j) + sample(b,bx+i,by+j);
                };
                float gx = .25f*(both(1,0)-both(-1,0));
                float gy = .25f*(both(0,1)-both(0,-1));
                float weight = 1.f/(1.f + e*e/400.f);
                xx+=weight*gx*gx; xy+=weight*gx*gy; yy+=weight*gy*gy;
                xe+=weight*gx*e; ye+=weight*gy*e;
            }
        double det = xx*yy-xy*xy;
        if (det < 1e-5) break;
        float du = float((yy*xe-xy*ye)/det), dv = float((xx*ye-xy*xe)/det);
        u = std::clamp(u+du, -1.f, 1.f);
        v = std::clamp(v+dv, -1.f, 1.f);
        if (du*du+dv*dv < .000025f) break;
    }

    // Validate on low-pass luminance. Limit the influence of small occlusions.
    double sa=0, sb=0, aa=0, bb=0, ab=0, error=0;
    int n=0;
    for (int y=3+std::max(0,-dy); y<h-3-std::max(0,dy); y+=sy)
        for (int x=3+std::max(0,-dx); x<w-3-std::max(0,dx); x+=sx) {
            float p=0, q=0;
            for (int j=-1; j<=1; ++j)
                for (int i=-1; i<=1; ++i) {
                    p+=sample(a,x+i-u*.5f,y+j-v*.5f);
                    q+=sample(b,x+i+dx+u*.5f,y+j+dy+v*.5f);
                }
            p/=9; q/=9;
            sa+=p; sb+=q; aa+=p*p; bb+=q*q; ab+=p*q;
            error+=std::min(40.f,std::abs(p-q));
            ++n;
        }
    if (n<16) return {0,0,false};
    double va=aa-sa*sa/n, vb=bb-sb*sb/n, cov=ab-sa*sb/n;
    bool ok = std::min(va,vb)>n*2 && cov>.60*std::sqrt(va*vb) && error<16*n;
    return {dx+u,dy+v,ok};
}
} // namespace

Shift align(Image reference, Image other) {
    int w=reference.width, h=reference.height;
    if (std::min(w,h)<12) return {0,0,false};
    int scale=1;
    while (scale<16 && std::min(w,h)>=scale*48) scale*=2;
    int dx=0, dy=0;
    for (int r=4; scale; scale/=2, r=2) {
        const int margin=r*scale, block=std::max(2,scale);
        const int sx=std::max(scale,w/56), sy=std::max(scale,h/56);
        int bestX=dx, bestY=dy;
        double best=1e30;
        for (int j=-r; j<=r; ++j) for (int i=-r; i<=r; ++i) {
            int tx=dx+i*scale, ty=dy+j*scale;
            double cost=0;
            for (int y=std::max(0,margin-dy); y<=h-block-std::max(0,margin+dy); y+=sy)
                for (int x=std::max(0,margin-dx); x<=w-block-std::max(0,margin+dx); x+=sx) {
                    float d=cell(reference,x,y,block)-cell(other,x+tx,y+ty,block);
                    cost+=std::min(std::abs(d),32.f);
                }
            // Prefer the smallest displacement for repeated patterns.
            if (cost<best || (cost==best && tx*tx+ty*ty<bestX*bestX+bestY*bestY)) {
                best=cost; bestX=tx; bestY=ty;
            }
        }
        dx=bestX; dy=bestY;
    }
    return refine(reference,other,dx,dy);
}

bool canResolve(const std::vector<Shift>& shifts) {
    // Four independent sampling phases are needed to separate the 2x2
    // aliases. Integer translations differ only in sign in this basis.
    using Phase = std::array<float,4>;
    std::vector<Phase> phases;
    for (Shift s : shifts) if (s.valid) {
        constexpr float pi=3.14159265f;
        float x=pi*s.x, y=pi*s.y;
        float a=std::cos(x), b=std::sin(x), c=std::cos(y), d=std::sin(y);
        phases.push_back({a*c,b*c,a*d,b*d});
    }
    if (phases.size()<4) return false;
    for (int k=0; k<4; ++k) {
        Phase axis{};
        float best=0;
        for (const auto& p : phases) {
            float norm=0;
            for (float v : p) norm+=v*v;
            if (norm>best) { best=norm; axis=p; }
        }
        if (best<.12f) return false;
        for (auto& p : phases) {
            float dot=0;
            for (int i=0; i<4; ++i) dot+=p[i]*axis[i];
            for (int i=0; i<4; ++i) p[i]-=axis[i]*(dot/best);
        }
    }
    return true;
}

namespace {
struct Tap {
    int x,y;
    float w00,w01,w10,w11,mass;
};

// Shift is constant over the image. Precompute each polyphase filter once
// per strip, including its unnormalized mass (closer samples count more).
Tap filter(float x, float y, bool sr) {
    int i=int(std::floor(x)), j=int(std::floor(y));
    float u=x-i, v=y-j;
    auto kernel = [sr](float d) { return sr ? std::exp(-4.5f*d*d) : 1.f-d; };
    float a=kernel(u), b=kernel(1-u), c=kernel(v), d=kernel(1-v);
    return {i,j,a*c,b*c,a*d,b*d,(a+b)*(c+d)};
}

struct RGB {
    float r,g,b;
    void add(const Byte* p, float w) {
        r+=w*p[0]; g+=w*p[1]; b+=w*p[2];
    }
};

template<bool SR>
void rows(const std::vector<Image>& frames, const std::vector<Shift>& shifts,
          Byte* dst, int stride, int y0, int y1) {
    constexpr int scale=SR ? 2 : 1;
    const Image ref=frames.front();
    const int w=ref.width, h=ref.height;
    struct Source { Image im; Tap taps[scale*scale]; };
    std::vector<Source> sources;
    sources.reserve(frames.size());
    for (size_t k=0; k<frames.size(); ++k) {
        if (!shifts[k].valid) continue;
        Source s{frames[k],{}};
        for (int j=0; j<scale; ++j) for (int i=0; i<scale; ++i)
            s.taps[j*scale+i]=filter(shifts[k].x+(i+.5f)/scale-.5f,
                                     shifts[k].y+(j+.5f)/scale-.5f,SR);
        sources.push_back(s);
    }

    for (int y=y0; y<y1; ++y) {
        Byte* out=dst+std::ptrdiff_t(y)*stride;
        for (int x=0; x<w*scale; ++x, out+=4) {
            int phase=y%scale*scale+x%scale;
            const Byte* anchor=pixel(ref,x/scale,y/scale);
            RGB sum{};
            float mass=0;
            for (const Source& s : sources) {
                const Tap& t=s.taps[phase];
                int i=x/scale+t.x, j=y/scale+t.y;
                RGB color{};
                float weight=t.mass;
                if (unsigned(i)<unsigned(w-1) && unsigned(j)<unsigned(h-1)) {
                    const Byte* p=pixel(s.im,i,j);
                    const Byte* q=p+s.im.stride;
                    color.add(p,t.w00); color.add(p+4,t.w01);
                    color.add(q,t.w10); color.add(q+4,t.w11);
                } else {
                    // Truncate the kernel at the image boundary.
                    weight=0;
                    auto add = [&](int col,int row,float tap) {
                        if (unsigned(col)<unsigned(w) && unsigned(row)<unsigned(h)) {
                            color.add(pixel(s.im,col,row),tap);
                            weight+=tap;
                        }
                    };
                    add(i,j,t.w00); add(i+1,j,t.w01);
                    add(i,j+1,t.w10); add(i+1,j+1,t.w11);
                    if (weight<=0) continue;
                }
                // A redescending range weight rejects local motion including
                // isoluminant color changes. The reference is always retained.
                float trust=1;
                if (&s!=sources.data()) {
                    float diff=std::max({std::abs(color.r-anchor[0]*weight),
                                         std::abs(color.g-anchor[1]*weight),
                                         std::abs(color.b-anchor[2]*weight)});
                    constexpr float limit=SR ? 80.f : 56.f;
                    if (diff>=limit*weight) continue;
                    if (diff>.5f*limit*weight) trust=2.f-diff*(2.f/limit)/weight;
                }
                sum.r+=trust*color.r; sum.g+=trust*color.g; sum.b+=trust*color.b;
                mass+=trust*weight;
            }
            float inv=1.f/mass;
            out[0]=Byte(sum.r*inv+.5f);
            out[1]=Byte(sum.g*inv+.5f);
            out[2]=Byte(sum.b*inv+.5f);
            out[3]=255;
        }
    }
}
} // namespace

void render(const std::vector<Image>& frames,const std::vector<Shift>& shifts,bool superRes,
            unsigned char* dst,int stride,int y0,int y1) {
    if (superRes) rows<true>(frames,shifts,dst,stride,y0,y1);
    else rows<false>(frames,shifts,dst,stride,y0,y1);
}
} // namespace burst
