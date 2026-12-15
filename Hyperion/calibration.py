"""Deterministic asset corrections for the pinned Hyperion v7 build."""
from math import log10, floor
from struct import unpack_from,pack_into

SPECTRAL="assets/spectral_film.bin"
MASTER="assets/s24_master_120_looks.bin"
PAPER_GAMMA={
 89:(1.272,1.132,1.018),90:(1.888,1.580,1.489),91:(2.160,2.005,2.067),
 92:(1.155,1.042,.957),93:(1.261,.983,.998),94:(1.256,1.038,.945),
 95:(1.288,1.041,1.),96:(1.238,.790,1.108)
}

def sample(values,x):
    x=min(255,max(0,x))
    n=min(254,floor(x))
    return values[n]+(x-n)*(values[n+1]-values[n])

def scala(data):
    # SPF1 film records follow shared camera spectra and paper tables.
    if unpack_from('<4s7I',data)!=(b'SPF1',1,89,2,33,81,256,0):
        raise ValueError('Unknown spectral format')
    p=data.index(b'agfa_scala_200x\0')
    if unpack_from('<3i',data,p+32)!=(65,2,-1):
        raise ValueError('Scala profile moved')
    curve=unpack_from('<768f',data,p+1032)[1::3]
    dmax=unpack_from('<f',data,p+5400+1024)[0]
    mid=sample(curve,3*255/7)
    if not curve[0]>mid>curve[-1] or abs(dmax-max(curve))>.001:
        raise ValueError('Expected a reversal density curve')
    # The monochrome shader samples a paper table even for reversal stocks.
    # Model direct transmission, normalized to 18% at the measured midpoint.
    exponent=-log10(.18)/(mid-min(curve))
    transmission=[min(1.,10**(-exponent*(i*dmax/255-min(curve)))) for i in range(256)]
    out=bytearray(data)
    pack_into('<256f',out,p+5400,*transmission)
    return bytes(out)

def papers(data):
    if unpack_from('<4s3I',data)!=(b'S24M',2,243,256):
        raise ValueError('Unknown look format')
    out=bytearray(data)
    for idx,gamma in PAPER_GAMMA.items():
        start=16+idx*4096
        row=unpack_from('<1024f',data,start)
        for c,g in enumerate(gamma):
            d=row[c::4]
            # Find each layer's working point on the original measured curve.
            # Recenter paper whites and extend the toe for a direct camera exposure.
            target=g*(1.25 if idx==94 else 1.03)
            k=next(i for i in range(255) if d[i]<=target<d[i+1])
            center=k+(target-d[k])/(d[k+1]-d[k])
            for i in range(256):
                delta=i-127.5
                # Ease back to original extrema. Keep alpha and the inter-layer differences.
                scale=.48 if delta<0 else .68
                if idx in (93,96) and delta<0: scale=.36
                if idx in (90,91) and delta>0: scale=.48
                # Portra Endura is also the default paper for non-spectral
                # negatives. Retain its local slope for the enlarger.
                if idx==94: scale=.76 if delta<0 else .94
                extent=center if delta<0 else 255-center
                x=center+delta*(scale+(extent/127.5-scale)*(delta/127.5)**2)
                pack_into('<f',out,start+16*i+4*c,sample(d,x))
    return bytes(out)

# Creative mono derivatives in gen_extra_looks.py. The generic creative
# path mixes the source chroma back in, even for a panchromatic matrix.
MONO={178:78,179:75,180:76,191:87,192:76,193:75,207:87,208:87,211:76,227:63}
SLIDE={169:.66,177:.87,188:.84,194:.65,195:.77,196:.60,197:.73,199:.88,236:.86,237:.84,238:.84,239:.91,241:.79}

def mono_profiles(data,master,tsv):
    names={int(row.split('\t')[0]):row.split('\t')[2] for row in tsv.decode().splitlines()}
    out=bytearray(scala(data))
    records={}
    for p in range(len(data)-89*6468,len(data),6468):
        records[unpack_from('<i',data,p+32)[0]]=data[p:p+6468]
    for idx,parent in MONO.items():
        rec=bytearray(records[parent])
        if unpack_from('<i',rec,36)[0]!=2 or idx in records:
            raise ValueError('Invalid monochrome parent')
        pack_into('<32si',rec,0,names[idx].encode('ascii'),idx)
        # Keep the child density/contrast and native grain settings. Resample
        # the master row from [-3,3] into SPF1's [-3,4] exposure coordinates.
        d=unpack_from('<1024f',master,16+4096*idx)[1::4]
        for j in range(256):
            value=max(0.,sample(d,j*7/6))
            pack_into('<3f',rec,1032+12*j,value,value,value)
        # Anchor the neutral paper at middle grey, with a lifted black on
        # expired simulations. Keep parent spectral sensitivity unchanged.
        mid=sample(d,127.5)
        floor_y=.022 if idx in (191,192,193) else .009
        dmax=max(d)
        slope=7.7/(dmax-min(d))
        from math import exp
        w=(1-.18)/(.18-floor_y)
        y=[floor_y+(1-floor_y)/(1+w*exp(slope*(mid-dmax*j/255))) for j in range(256)]
        pack_into('<257f',rec,5400,*y,dmax)
        out.extend(rec)
    pack_into('<I',out,8,89+len(MONO))
    return bytes(out)

PUSHED_MONO={210:.90,212:.91,213:.90}

def slides(data):
    out=bytearray(data)
    for idx,rate in {**SLIDE,**PUSHED_MONO}.items():
        p=16+idx*4096
        row=unpack_from('<1024f',data,p)
        g=row[1::4]
        if idx in SLIDE:
            k=next(i for i in range(255) if g[i]>=g[-1]+1>g[i+1])
            center=k+(g[k]-g[-1]-1)/(g[k]-g[k+1])
        else:
            center=127.5
        for j in range(256):
            t=j-center
            edge=center if t<0 else 255-center
            x=center+t*(rate+(1-rate)*(t/edge)**2)
            for c in range(3):
                pack_into('<f',out,p+16*j+4*c,sample(row[c::4],x))
    return bytes(out)
