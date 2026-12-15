from pathlib import Path
import urllib.request as net
import shutil, zipfile, concurrent.futures

root = Path('.tools')
sdk = 'https://dl.google.com/android/repository/'
packages = {
    'gradle-8.10.2': 'https://downloads.gradle.org/distributions/gradle-8.10.2-bin.zip',
    'sdk/platforms/android-35': sdk+'platform-35_r02.zip',
    'sdk/build-tools/35.0.0': sdk+'build-tools_r35_windows.zip',
    'sdk/platform-tools': sdk+'platform-tools-latest-windows.zip'
}

def install(item):
    path, url = item
    dest = root/path
    if dest.exists(): return
    temp = root/(dest.name+'.unpack')
    temp.mkdir(parents=True, exist_ok=True)
    archive = temp/'package.zip'
    with net.urlopen(url,timeout=90) as data, archive.open('wb') as out:
        shutil.copyfileobj(data,out)
    with zipfile.ZipFile(archive) as z:
        z.extractall(temp)
    dest.parent.mkdir(parents=True, exist_ok=True)
    next(p for p in temp.iterdir() if p.is_dir()).rename(dest)
    archive.unlink()
    print(dest)

with concurrent.futures.ThreadPoolExecutor(4) as pool:
    list(pool.map(install,packages.items()))
