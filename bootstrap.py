from pathlib import Path
import urllib.request as net
import shutil, zipfile, concurrent.futures, hashlib

root = Path('.tools')
sdk = 'https://dl.google.com/android/repository/'
packages = {
    'gradle-8.10.2': 'https://downloads.gradle.org/distributions/gradle-8.10.2-bin.zip',
    'sdk/platforms/android-35': sdk+'platform-35_r02.zip',
    'sdk/build-tools/35.0.0': sdk+'build-tools_r35_windows.zip',
    'sdk/platform-tools': sdk+'platform-tools-latest-windows.zip'
}

digests = {
    'gradle-8.10.2': '31c55713e40233a8303827ceb42ca48a47267a0ad4bab9177123121e71524c26',
    'sdk/platforms/android-35': '0988cacad01b38a18a47bac14a0695f246bc76c1b06c0eeb8eb0dc825ab0c8e0',
    'sdk/build-tools/35.0.0': '5753c679a1b90bcf6fbc9945a2ce39dfb9e74f1df0831a1e1866ae5b594326f0'
}

def download(url, archive):
    # 固定版本的大文件断线后从上次写入处续传。
    for attempt in range(4):
        offset = archive.stat().st_size if archive.exists() else 0
        req = net.Request(url, headers={'Range': f'bytes={offset}-'} if offset else {})
        try:
            with net.urlopen(req, timeout=90) as data:
                append = data.status == 206 and offset > 0
                with archive.open('ab' if append else 'wb') as out:
                    shutil.copyfileobj(data, out)
                if data.length not in (None, 0):
                    raise IOError('下载不完整')
            if zipfile.is_zipfile(archive):
                return
        except OSError:
            if attempt == 3:
                raise
    raise IOError(url)

def install(item):
    path, url = item
    dest = root/path
    if dest.exists(): return
    temp = root/(dest.name+'.unpack')
    temp.mkdir(parents=True, exist_ok=True)
    archive = temp/'package.zip'
    download(url, archive)
    if path in digests and hashlib.sha256(archive.read_bytes()).hexdigest() != digests[path]:
        archive.unlink()
        raise ValueError(f'{path} SHA-256 校验失败')
    with zipfile.ZipFile(archive) as z:
        z.extractall(temp)
    dest.parent.mkdir(parents=True, exist_ok=True)
    next(p for p in temp.iterdir() if p.is_dir()).rename(dest)
    archive.unlink()
    print(dest)

with concurrent.futures.ThreadPoolExecutor(4) as pool:
    list(pool.map(install,packages.items()))
