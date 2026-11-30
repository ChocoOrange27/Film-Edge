from pathlib import Path
import sys, zipfile
folder,archive=map(Path,sys.argv[1:])
with zipfile.ZipFile(archive,'w',zipfile.ZIP_DEFLATED,compresslevel=6) as z:
    for file in sorted(folder.rglob('*')):
        if file.is_file() and not file.name.startswith('._'):
            z.write(file,file.relative_to(folder.parent))
print(archive)
