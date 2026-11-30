"""Write and verify the real Finder icon view while the image is mounted."""
import json
import pathlib
import sys

ROOT = pathlib.Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / '.cache/dmg-python'))
from ds_store import DSStore
from mac_alias import Alias

mount = pathlib.Path(sys.argv[1])
mode = sys.argv[2] if len(sys.argv) > 2 else 'write'
background = mount / '.background/background.tiff'
store = mount / '.DS_Store'
positions = {'Film Edge.app': (185, 236), 'Applications': (535, 236)}

if mode == 'write':
    with DSStore.open(str(store), 'w+') as settings:
        settings['.']['vSrn'] = ('long', 1)
        settings['.']['icvl'] = ('type', b'icnv')
        settings['.']['bwsp'] = {
            'WindowBounds': '{{180, 130}, {720, 440}}',
            'ShowStatusBar': False, 'ShowTabView': False,
            'ShowToolbar': False, 'ShowPathbar': False,
            'ShowSidebar': False, 'ContainerShowSidebar': False,
            'PreviewPaneVisibility': False,
        }
        settings['.']['icvp'] = {
            'viewOptionsVersion': 1, 'backgroundType': 2,
            'backgroundColorRed': 0.975, 'backgroundColorGreen': 0.967,
            'backgroundColorBlue': 0.943,
            'backgroundImageAlias': Alias.for_file(str(background)).to_bytes(),
            'gridOffsetX': 0.0, 'gridOffsetY': 0.0, 'gridSpacing': 100.0,
            'arrangeBy': 'none', 'showIconPreview': False,
            'showItemInfo': False, 'labelOnBottom': True,
            'textSize': 14.0, 'iconSize': 96.0,
            'scrollPositionX': 0.0, 'scrollPositionY': 0.0,
        }
        for name, point in positions.items():
            settings[name]['Iloc'] = point

with DSStore.open(str(store), 'r') as settings:
    assert settings['.']['icvl'][1] == b'icnv'
    view = settings['.']['icvp']
    assert view['backgroundType'] == 2 and view['iconSize'] == 96.0
    assert settings['.']['bwsp']['ShowToolbar'] is False
    for name, point in positions.items():
        assert tuple(settings[name]['Iloc']) == point
    alias = Alias.from_bytes(view['backgroundImageAlias'])
    assert alias.target.filename == 'background.tiff'
assert (mount / 'Film Edge.app/Contents/MacOS/Film Edge').is_file()
assert (mount / 'Applications').is_symlink()
assert (mount / 'Applications').readlink() == pathlib.Path('/Applications')
assert background.is_file()
print(json.dumps({'finderLayoutVerified': True, 'applicationPosition': positions['Film Edge.app'], 'applicationsPosition': positions['Applications'], 'installTarget': '/Applications', 'background': alias.target.filename}))
