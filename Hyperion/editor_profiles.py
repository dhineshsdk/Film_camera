"""Build display-referred JPEG profiles from the stock curves and the packaged palette."""
import numpy as np
from calibration import MONO
def responses(master,swatches,catalog,spectral):
    lut=np.frombuffer(master,dtype='<f4',offset=16).reshape(243,256,4)
    sw=np.frombuffer(swatches,dtype='u1',offset=10).reshape(243,20)[:,:18].reshape(-1,6,3).astype(float)
    categories=np.array([int(s.split('\t')[1]) for s in catalog.decode().splitlines()])
    ref=np.median(sw[categories==0],axis=0)
    luma=np.array([.2126,.7152,.0722])
    src=ref-(ref@luma)[:,None]
    I=np.eye(3)
    # Regularization keeps poorly represented colors near the ungraded JPEG.
    pinv=np.linalg.solve(src.T@src+520*I,src.T)
    x=np.linspace(0,1,256)
    import struct
    # Integrate the packaged spectral sensitivities over broad RGB bands.
    # These modest mix adjustments keep the JPEG response stable in sRGB.
    sensitivity={}
    for pos in range(len(spectral)-89*6468,len(spectral),6468):
        idx=struct.unpack_from("<i",spectral,pos+32)[0]
        sens=np.frombuffer(spectral,"<f4",243,pos+60).reshape(81,3)
        bands=np.stack([sens[44:65].mean(0),sens[27:44].mean(0),sens[9:27].mean(0)],axis=1)
        sensitivity[idx]=bands / np.maximum(bands.sum(1,keepdims=True),1e-6)
    output=bytearray()
    for idx,row in enumerate(lut):
        mono=categories[idx]==3 or idx in MONO
        tinted=idx in (232,233,234,235)
        mat=I+pinv@(sw[idx]-ref)
        mat=mat.T
        mat+=(1-mat.sum(axis=1))[:,None]*luma
        if mono or tinted: mat=np.tile(luma,(3,1))
        if idx in sensitivity:
            mat=.88*mat+.12*sensitivity[idx]
        # Sample a finite scene range around the working point. Blend with
        # the original JPEG to avoid developing an already graded file twice.
        rgb=row[:,:3].astype(float)
        if rgb[0,1]>rgb[-1,1]:rgb=-rgb
        rgb=np.maximum.accumulate(rgb,axis=0)
        density=rgb@luma
        center=127.5 if row[0,1]<row[-1,1] else np.interp(-row[-1,1]-1,rgb[:,1],np.arange(256))
        exposure=42.5*np.log10((x**2.2+.003)/.183)
        d=np.interp(center+exposure,np.arange(256),density)
        response=(d-d[0])/max(1e-6,d[-1]-d[0])
        # Preserve endpoints and 18% mid-grey, retain stock toe and shoulder.
        midpoint=np.interp(.46,x,response)
        remap=np.interp(response,[0,np.clip(midpoint,.01,.99),1],[0,.46,1])
        tone=.52*x+.48*remap
        # Vary local contrast using the profile's grain strength. Keep the
        # end points fixed and avoid adding spatial noise to the exported LUT.
        if mono:
            grain=swatches[10+idx*20+19]/100
            tone+=1.7*(grain-.65)*tone*(1-tone)*(tone-.5)
        offset=sw[idx][[0,5]]-ref[[0,5]]
        offset-= (offset@luma)[:,None]
        if mono:offset*=0
        if tinted:
            offset=np.array({232:[[-4,-2,6],[4,-1,7]],233:[[12,1,-12],[19,5,-19]],234:[[-16,1,22],[-10,6,18]],235:[[-4,-1,8],[9,1,-4]]}[idx])
        t=tone[:,None]*255+(4*x*(1-x))[:,None]*((1-x[:,None])*offset[0]+x[:,None]*offset[1])
        curve=np.maximum.accumulate(np.clip(t.round(),0,255),axis=0).astype('u1')
        assert np.isfinite(mat).all() and np.isfinite(t).all()
        output+=np.round(mat*1024).astype('>i4').tobytes()+curve.T.tobytes()
    return output
