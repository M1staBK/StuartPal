import numpy as np, cv2, json, math, sys
from PIL import Image
d=sys.argv[1]; out=sys.argv[2]
spec=json.load(open(d+'/spec.json'))
def ld(n): return np.array(Image.open(f'{d}/{n}')).astype(np.float32)/255
def over(base,top,dx=0,dy=0,alpha=1.0):
    h,w=base.shape[:2]
    t=top.copy()
    M=np.float32([[1,0,dx],[0,1,dy]])
    t=cv2.warpAffine(t,M,(w,h),flags=cv2.INTER_LINEAR)
    a=t[...,3:4]*alpha
    pre_b=base[...,:3]*base[...,3:]
    ob=t[...,:3]*a+pre_b*(1-a)
    oa=a+base[...,3:]*(1-a)
    return np.concatenate([ob/np.maximum(oa,1e-5),oa],2)
bg=np.zeros((1020,648,4),np.float32); bg[...,3]=0
frames=[]
arm=ld('arm.png'); armL=np.roll(cv2.flip(arm,1),int(round(2*162*2-648)),axis=1); leg=ld('legbody.png')
O=2
for i in range(7):
    yaw=90*i/6; cs=math.cos(math.radians(yaw))
    img=bg.copy()
    front=1.0 if yaw>=22 else 0.0
    for sgn in (1,-1):
        img=over(img,leg,sgn*spec['LEG_LAT']*cs*O,0)
        img=over(img,ld(f'shoe_{i}.png'),sgn*spec['LEG_LAT']*cs*O,0)
    img=over(img,arm,spec['ARM_LAT']*cs*O,0)           # far arm behind
    img=over(img,armL,-spec['ARM_LAT']*cs*O,0,1-front)
    img=over(img,ld(f'body_{i}.png'))
    img=over(img,armL,-spec['ARM_LAT']*cs*O,0,front)
    frames.append(img)
bgc=np.array([0.20,0.21,0.27],np.float32)
def flat(f): return f[...,:3]*f[...,3:]+bgc*(1-f[...,3:])
sheet=np.concatenate([flat(f) for f in frames],1)
Image.fromarray((np.clip(sheet,0,1)*255).astype(np.uint8)).save(out)
# phone-scale preview (bodyH 64dp @2.8)  -> 179px tall, drawn with area downsample
sm=[cv2.resize(flat(f),(int(648*0.28),int(1020*0.28)),interpolation=cv2.INTER_AREA) for f in frames]
Image.fromarray((np.clip(np.concatenate(sm,1),0,1)*255).astype(np.uint8)).resize((int(648*0.28)*7*2,int(1020*0.28)*2),Image.NEAREST).save(out.replace('.png','_small.png'))
