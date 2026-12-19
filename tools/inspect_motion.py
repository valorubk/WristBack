#!/usr/bin/env python3
"""Read one private snapshot. Show sampling delays and observed motion, without assigning intent."""
import argparse
import csv
import datetime
from pathlib import Path
from statistics import median

def describe(path, details):
    with path.open() as src:
        data=csv.reader(src)
        meta=next(data)
        samples=[(int(row[0]),row[1],*map(float,row[2:])) for row in data]
    print(datetime.datetime.fromtimestamp(int(meta[0])/1000).strftime("%m-%d %H:%M:%S.%f")[:-3],
          meta[1],meta[2],meta[16] if len(meta)==18 else "",meta[5],meta[15],meta[-1],"信号",meta[7],"进度",meta[11:13])
    for kind in ('G','A'):
        rows=[s for s in samples if s[1]==kind]
        deltas=[b[0]-a[0] for a,b in zip(rows,rows[1:])]
        if not deltas:continue
        peak=[round(max(abs(v[i]) for v in rows),2) for i in range(2,5)]
        print("  %s  %d 点，间隔中位/最大 %d/%d ms，延迟中位/最大 %d/%d ms，三轴绝对峰值 %s"%
              (kind,len(rows),median(deltas),max(deltas),median(v[5] for v in rows),max(v[5] for v in rows),peak))
        if details and kind=='G':
            print("  横轴同向转动分段（时间相对片段末尾，单位 ms，角度仅为近似值）")
            parts=[]
            for a,b in zip(rows,rows[1:]):
                dt=b[0]-a[0]
                if dt>150 or dt<=0 or abs(b[2])<.55:continue
                high=b[2]>0
                if not parts or parts[-1][0]!=high or b[0]-parts[-1][2]>180:
                    parts.append([high,a[0],b[0],0,0])
                p=parts[-1]
                p[2]=b[0]
                p[3]+=b[2]*dt*.05729578
                p[4]+=(b[3]**2+b[4]**2)**.5*dt*.05729578
            for _,begin,end,angle,other in parts:
                if abs(angle)>5: print("   %5d ~ %4d  横轴 %+5.1f°  其他轴 %5.1f°"%(begin,end,angle,other))

if __name__=='__main__':
    ap=argparse.ArgumentParser(description=__doc__)
    ap.add_argument("input",type=Path)
    ap.add_argument("--detail", action="store_true")
    ap.add_argument("--last",type=int,default=12)
    args=ap.parse_args()
    paths=sorted(args.input.glob('[0-9]*.csv'))[-args.last:] if args.input.is_dir() else [args.input]
    for p in paths:describe(p,args.detail)
