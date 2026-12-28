#include "../../main/cpp/Burst.h"
#include <algorithm>
#include <cassert>
#include <cmath>
#include <cstdio>
#include <random>

using namespace burst;
namespace {
using Byte = unsigned char;
constexpr int W=192, H=144;
struct Photo {
    int w,h,stride;
    std::vector<Byte> buf;
    explicit Photo(int scale=1) : w(W*scale), h(H*scale), stride(w*4+12), buf(stride*h,77) {}
    Byte* at(int x,int y) { return buf.data()+stride*y+4*x; }
    Image view() { return {buf.data(),w,h,stride}; }
};

float scene(double x,double y) {
    // Broad structure for alignment, plus detail above input Nyquist.
    return float(122+26*std::sin(.077*x+.002*x*y)+24*std::cos(.19*y-.003*x*y)
                 +20*std::cos(.015*x+.0009*y*y)+18*std::sin(3.55*x+.11*y)
                 +14*std::cos(3.72*y-.12*x));
}

std::mt19937 rng(41);
void synth(Photo& p, float dx=0, float dy=0, float noise=0) {
    std::normal_distribution<float> normal;
    for (int y=0;y<H;++y) for (int x=0;x<W;++x) {
        Byte* q=p.at(x,y);
        for (int c=0;c<3;++c)
            q[c]=Byte(std::clamp(scene(x-dx,y-dy)+noise*normal(rng)+.5f,0.f,255.f));
        q[3]=255;
    }
}

void checkPhases() {
    std::vector<Shift> s{{0,0,true},{.5f,0,true},{0,.5f,true},{.5f,.5f,false}};
    assert(!canResolve(s));
    s[3].valid=true;
    assert(canResolve(s));
    s[3]={1.5f,-2,true};
    assert(!canResolve(s));
    s.assign(8,{0,0,true});
    assert(!canResolve(s));
    for (int i=0;i<8;++i) s[i]={.17f*i,0,true};
    assert(!canResolve(s));
    for (int i=0;i<8;++i) s[i].y=s[i].x;
    assert(!canResolve(s));
}

void checkAlign() {
    Photo a,b;
    synth(a);
    auto same=align(a.view(),a.view());
    assert(same.valid && same.x==0 && same.y==0);
    synth(b,-3.25f,2.5f,3);
    auto shift=align(a.view(),b.view());
    std::printf("translation -3.25, 2.50 -> %.3f, %.3f\n",shift.x,shift.y);
    assert(shift.valid && std::hypot(shift.x+3.25f,shift.y-2.5f)<.15f);
    for (int y=0;y<H;++y) for (int x=0;x<W;++x) {
        Byte* q=b.at(x,y);
        q[0]=q[1]=q[2]=Byte(120+60*std::sin(.12*x)+32*std::cos(.1*y));
    }
    assert(!align(a.view(),b.view()).valid);
    std::fill(b.buf.begin(),b.buf.end(),127);
    assert(!align(a.view(),b.view()).valid);
}

void checkNight() {
    std::vector<Photo> photos(6);
    std::vector<Image> frames;
    std::vector<Shift> shifts;
    for (auto& p:photos) {
        synth(p,0,0,10);
        if (&p!=photos.data()) {
            int start=56+int(frames.size())*4;
            for (int y=44;y<84;++y) for (int x=start;x<start+40;++x) {
                auto q=p.at(x,y);
                q[0]=255; q[1]=0; q[2]=0;
            }
        }
        frames.push_back(p.view());
        auto s=align(frames.front(),p.view());
        assert(s.valid);
        shifts.push_back(s);
    }
    assert(!canResolve(shifts));
    Photo out;
    render(frames,shifts,false,out.buf.data(),out.stride,0,H);
    double before=0,after=0;
    for (int y=0;y<H;++y) for (int x=0;x<W;++x) {
        assert(out.at(x,y)[3]==255);
        for (int c=0;c<3;++c) {
            int a=photos[0].at(x,y)[c], b=out.at(x,y)[c];
            if (x>=80 && x<95 && y>=48 && y<80) assert(a==b);
            if (x>=50 && x<120) continue;
            before+=std::pow(a-scene(x,y),2);
            after+=std::pow(b-scene(x,y),2);
        }
    }
    std::printf("night gain %.2f dB\n",10*std::log10(before/after));
    assert(after<before*.36);
}

void checkSR() {
    std::vector<Photo> photos(4);
    std::vector<Image> frames;
    std::vector<Shift> shifts;
    for (int k=0;k<4;++k) {
        float dx=(k%2)*.5f, dy=(k/2)*-.5f;
        synth(photos[k],dx,dy);
        frames.push_back(photos[k].view());
        auto s=align(frames[0],frames[k]);
        std::printf("phase %.2f, %.2f -> %.3f, %.3f\n",dx,dy,s.x,s.y);
        assert(s.valid && std::hypot(dx-s.x,dy-s.y)<.12f);
        shifts.push_back(s);
    }
    assert(canResolve(shifts));
    Photo out(2), strip(2);
    render(frames,shifts,true,out.buf.data(),out.stride,0,out.h);
    render(frames,shifts,true,strip.buf.data(),strip.stride,7,81);
    for (int y=0;y<out.h;++y) for (int i=0;i<out.stride;++i) {
        int index=y*out.stride+i;
        assert(strip.buf[index]==(y>=7 && y<81 && i<4*out.w ? out.buf[index] : 77));
    }
    double base=0,multi=0;
    auto ref=[&](int x,int y){return photos[0].at(x,y)[0];};
    for (int y=2;y<out.h-2;++y) for (int x=2;x<out.w-2;++x) {
        double u=x*.5-.25, v=y*.5-.25;
        int i=int(u), j=int(v);
        double truth=scene(u,v);
        u-=i; v-=j;
        double bilinear=(1-v)*((1-u)*ref(i,j)+u*ref(i+1,j))
                         +v*((1-u)*ref(i,j+1)+u*ref(i+1,j+1));
        base+=std::pow(bilinear-truth,2);
        multi+=std::pow(out.at(x,y)[0]-truth,2);
    }
    std::printf("SR gain over bilinear %.2f dB\n",10*std::log10(base/multi));
    assert(multi<base*.75);

    // Aligned intruder appears in all non-reference frames. Saturated
    // red should contribute nothing inside the occluded area.
    for (int k=1;k<4;++k)
        for (int y=40;y<60;++y) for (int x=40;x<60;++x) {
            Byte* q=photos[k].at(x,y);
            q[0]=255; q[1]=q[2]=0;
        }
    render(frames,shifts,true,out.buf.data(),out.stride,80,120);
    render({frames[0]},{shifts[0]},true,strip.buf.data(),strip.stride,80,120);
    for (int y=84;y<116;++y) for (int x=84;x<116;++x)
        for (int c=0;c<4;++c) assert(out.at(x,y)[c]==strip.at(x,y)[c]);
}
void checkEdges() {
    Photo a;
    synth(a);
    for (bool sr : {false,true}) {
        Photo out(sr ? 2 : 1);
        render({a.view(),a.view(),a.view()},{{0,0,true},{-4.4f,3.7f,true},{5,-7,true}},
               sr,out.buf.data(),out.stride,1,out.h);
        for (int y=0;y<out.h;++y) for (int i=0;i<out.stride;++i) {
            Byte value=out.buf[y*out.stride+i];
            if (y==0 || i>=out.w*4) assert(value==77);
            else if (i%4==3) assert(value==255);
        }
    }
}
} // namespace

int main() {
    std::setbuf(stdout,nullptr);
    checkPhases();
    checkAlign();
    checkNight();
    checkSR();
    checkEdges();
    std::puts("Burst tests passed");
}
