#!/usr/bin/env python3
"""Read only WristBack private diagnostics from a paired watch, or replay a local copy."""
from argparse import ArgumentParser
from collections import Counter
from pathlib import Path
import csv
import io
import os
import re
import shutil
import subprocess
import tarfile
import tempfile
from datetime import datetime

ROOT = Path(__file__).resolve().parents[1]
PACKAGE = "dev.round.wristback"
SOURCE = ROOT / "app/src/main/java/dev/round/wristback/MotionDetector.java"
def export(port, target, serial):
    sdk = Path(os.environ.get("ANDROID_HOME", "~/Library/Android/sdk")).expanduser()
    adb = [str(sdk/"platform-tools/adb"), "-P", str(port)]
    lines = subprocess.check_output(adb+["devices", "-l"],text=True,timeout=12).splitlines()
    matches = []
    for row in lines:
        m = re.match(r"^(.+?)\s+device\s+(.+)$", row)
        if not m or (serial and m[1]!=serial):
            continue
        emu=m[1].startswith("emulator-")
        if target=="watch" and not emu and {"model:M2522W1","device:lingxilte"}.issubset(m[2].split()):
            matches.append(m[1])
        if target=="emulator" and emu:
            matches.append(m[1])
    if len(matches)!=1:
        raise SystemExit("未找到唯一匹配设备，请核对连接或用 --serial 指定。")
    adb.extend(["-s",matches[0]])
    data=subprocess.check_output(adb+["exec-out","run-as",PACKAGE,"tar","-cf","-","-C",
                                     "no_backup/gestures","."],timeout=45)
    if len(data)>4*1024*1024:
        raise SystemExit("归档超出预计上限，已停止。")
    base=ROOT/"diagnostics"/target
    base.mkdir(mode=0o700,parents=True,exist_ok=True)
    try:
        archive=tarfile.open(fileobj=io.BytesIO(data),mode="r:")
    except tarfile.TarError:
        raise SystemExit("没有读到可用日志，请确认已安装调试版并开启记录。") from None
    dest=Path(tempfile.mkdtemp(prefix=datetime.now().strftime("%Y%m%d-%H%M%S-"),dir=base))
    with archive:
        for entry in archive:
            name=entry.name.removeprefix("./")
            if not re.fullmatch(r"(?:[0-9]+_[0-9]+|states|previous)\.csv",name):
                continue
            if not entry.isfile() or not 0<=entry.size<=128*1024:
                raise SystemExit("日志类型或大小异常，已停止。")
            with (dest/name).open("xb") as out, archive.extractfile(entry) as src:
                shutil.copyfileobj(src,out)
    return dest

def summarize(folder):
    gates=Counter()
    holds=Counter()
    counts=Counter()
    for name in ("previous.csv","states.csv"):
        path=folder/name
        if not path.is_file():
            continue
        with path.open() as f:
            for row in csv.reader(f):
                if len(row)<4 or row[1] not in ("1.1","1.2","1.3","1.4","1.5","1.6"):continue
                if row[2]=="START" and row[-1]=="REUSE":counts["reuse"]+=1
                if row[2]=="GATE":gates[row[3]]+=1
                if row[2]=="HOLD":holds[row[3]]+=1
                if row[2]=="STOP" and len(row)==9:
                    counts["sessions"]+=1
                    for key,n in zip(["ms","gyro","accel","early","stale"],row[4:]):
                        counts[key]+=int(n)
    print("状态进入次数",dict(gates),"复用传感器",counts["reuse"],"次")
    if holds:
        print("翻腕保亮  起手 %d 次，系统接受操作后保亮 %d 次，保亮请求被拒 %d 次"%
              (holds["BEGIN"],holds["CONFIRM"],holds["DENIED"]))
    print("已结束监听 %d 次，共 %.1f 秒，陀螺仪 %d 点，加速度计 %d 点，预热忽略 %d，延迟丢弃 %d"%
          (counts["sessions"],counts["ms"]/1000,counts["gyro"],counts["accel"],counts["early"],counts["stale"]))
    with tempfile.TemporaryDirectory() as tmp:
        subprocess.run(["javac","-encoding","UTF-8","-d",tmp,str(SOURCE),str(ROOT/"tools/LegacyDetector.java"),str(ROOT/"tools/Replay.java")],check=True)
        subprocess.run(["java","-cp",tmp,PACKAGE+".Replay",str(folder)],check=True)

if __name__=="__main__":
    os.umask(0o077)
    ap=ArgumentParser(description=__doc__)
    ap.add_argument("--port",type=int,default=int(os.getenv("ANDROID_ADB_SERVER_PORT","5037")))
    ap.add_argument("--serial")
    ap.add_argument("--target",choices=("watch","emulator"),default="watch")
    ap.add_argument("--local",type=Path)
    args=ap.parse_args()
    folder=args.local if args.local else export(args.port,args.target,args.serial)
    print("本地副本",folder,flush=True)
    summarize(folder)
