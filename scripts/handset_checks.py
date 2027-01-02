"""Judging rules shared by the handset scripts. No phone access, so they can be unit tested."""
import json, os, pathlib, statistics

BUDGETS = pathlib.Path(__file__).with_name('perf-budgets.json')
DARK_PREVIEW_LUMA = 40


def scene_is_dark():
    return os.environ.get('PHOTON_DARK') == '1'


UNJUDGED = []  # everything this process could not judge, for its exit code
PROBLEM_LOG = r'FATAL EXCEPTION|Fatal signal|ANR in com\.particlesdevs|ImageSavingError|recorder failed|Recording failed'
EXIT_NOT_JUDGED = 2
ALIASES = {'hlg10': 'hlg'}
REPEATABLE = ('ls', 'cat', 'stat', 'dumpsys', 'logcat -d', 'pidof', 'df', 'getprop', 'date', 'f=$(mktemp',
              'input keyevent WAKEUP', 'am start', 'am force-stop')


def black(message, notes):
    """A black picture is a failure in a lit scene; in a dark one it cannot be judged."""
    if not scene_is_dark():
        return [message]
    notes.append(message)
    UNJUDGED.append(message)
    return []


def verdict(problems, notes):
    return 'FAIL' if problems else 'NOT JUDGED' if notes else 'PASS'


def exit_code(failures):
    return 1 if failures else EXIT_NOT_JUDGED if UNJUDGED else 0


def setting_kept(chips, name, label):
    """The chip may add a unit or decimals (12 shows as 12.5 MP) or shorten HLG10 to HLG."""
    want = label.lower()
    want = ALIASES.get(want, want)
    for chip in chips:
        if chip.startswith(name + ' '):
            got = chip[len(name) + 1:].lower().split(',')[0]
            return got == want or got.startswith(want + ' ') or got.startswith(want + '.')
    return False


def safe_to_repeat(args):
    """An adb command that may run again after a dropped link: it reads, wakes or launches."""
    return args[0] == 'pull' or (args[0] == 'shell' and args[1].startswith(REPEATABLE))


def over_budget(name, values, budgets=None):
    """Problems for one timing series, in seconds; a missing measurement is a problem too."""
    if budgets is None:
        budgets = json.loads(BUDGETS.read_text())
    limit = budgets.get(name)
    if limit is None:
        return [f'{name}: no budget in {BUDGETS.name}']
    good = [v for v in values if v is not None]
    problems = []
    if len(good) != len(values) or not good:
        problems.append(f'{name}: {len(values) - len(good)} of {len(values)} runs not measured')
    if good and statistics.median(good) > limit['median']:
        problems.append(f'{name}: median {statistics.median(good):.2f}s over {limit["median"]}s')
    if good and max(good) > limit['worst']:
        problems.append(f'{name}: worst {max(good):.2f}s over {limit["worst"]}s')
    return problems


def hyperlapse_problems(got, recorded_seconds, speed, size):
    """The movie plays at 30 fps and lasts the recording divided by the speed, at the chosen size."""
    problems = []
    if sorted((got['width'], got['height'])) != sorted(size):
        problems.append(f"size {got['width']}x{got['height']}, chose {size[0]}x{size[1]}")
    want = recorded_seconds * 30 / speed
    # Start and stop take about a second of recording each.
    slack = max(3, want * 0.1) + 60 / speed
    if abs(got['frames'] - want) > slack:
        problems.append(f"{got['frames']} frames, expected about {want:.0f}")
    fps = got['frames'] / got['duration'] if got['duration'] else 0
    if not 28 <= fps <= 32:
        problems.append(f'plays at {fps:.1f} fps, not 30')
    return problems


def restarted(before, after):
    """Services that lost a process; a new extra process or a new order is not a restart."""
    return [f'{name} restarted {before[name]}->{after.get(name, "")}' for name in before
            if not set(before[name].split()) <= set(after.get(name, '').split())]
