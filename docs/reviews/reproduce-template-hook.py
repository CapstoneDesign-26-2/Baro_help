"""클론한 템플릿 훅의 경계 동작 재현. 실제 프로젝트 파일은 수정하지 않는다."""
import json
import pathlib
import shutil
import subprocess
import tempfile

SOURCE = pathlib.Path(__file__).resolve().parents[2] / 'ai_template'
RESULTS = []

def cmd(args, cwd):
    return subprocess.run(args, cwd=cwd, input='', text=True, capture_output=True, check=True)

def init(base, name):
    root = base / name
    root.mkdir()
    shutil.copytree(SOURCE / '.agents', root / '.agents')
    (root / 'src').mkdir()
    (root / 'src/main.demo').write_text('baseline\n')
    cmd(['git', 'init', '-q'], root)
    cmd(['git', 'add', '.'], root)
    # 이 스크립트가 만든 임시 저장소에만 기준 커밋을 생성한다.
    cmd(['git', '-c', 'user.name=Harness Audit', '-c', 'user.email=audit@example.invalid',
         '-c', 'commit.gpgsign=false', 'commit', '-qm', 'baseline'], root)
    return root

def hook(root, name, cwd=None, relative=False, payload=None):
    script = '.agents/hooks/finish-check.mjs' if relative else str(root / '.agents/hooks/finish-check.mjs')
    r = subprocess.run(['node', script], cwd=cwd or root,
                       input=json.dumps(payload or {}), text=True, capture_output=True)
    output = json.loads(r.stdout) if r.stdout else {}
    reason = output.get('reason', '')
    item = dict(case=name, exit=r.returncode, docs_reminder='1) 코드가 변경' in reason,
                commit_reminder='2) 작업이 일단락' in reason,
                stderr=r.stderr.splitlines()[0:3])
    RESULTS.append(item)
    return item

with tempfile.TemporaryDirectory(prefix='baro-harness-audit-') as temp:
    base = pathlib.Path(temp)
    r = init(base, 'basic')
    hook(r, 'clean')
    (r / 'src/main.demo').write_text('changed\n')
    hook(r, 'code_only')
    hook(r, 'same_change_repeat')
    hook(r, 'another_session_same_change', payload={'session_id': 'another-session'})
    (r / 'src/main.demo').write_text('changed_again\n')
    (r / 'README.md').write_text('unrelated typo fix\n')
    hook(r, 'code_plus_unrelated_readme')
    hook(r, 'codex_relative_command_from_subdirectory', cwd=r / 'src', relative=True)
    hook(r, 'absolute_script_from_subdirectory', cwd=r / 'src')
    r = init(base, 'index')
    f = r / 'src/main.demo'
    f.write_text('index_one\n')
    cmd(['git', 'add', 'src/main.demo'], r)
    f.write_text('working_tree\n')
    hook(r, 'index_version_one_status_MM')
    f.write_text('index_two\n')
    cmd(['git', 'add', 'src/main.demo'], r)
    f.write_text('working_tree\n')
    hook(r, 'index_version_two_same_status_and_worktree')
    r = init(base, 'rename')
    cmd(['git', 'mv', 'src/main.demo', 'src/main.md'], r)
    hook(r, 'code_renamed_to_markdown')
    r = init(base, 'recursion')
    (r / 'src/main.demo').write_text('changed\n')
    hook(r, 'active_stop_guard', payload={'stop_hook_active': True})

print(json.dumps(RESULTS, ensure_ascii=False, indent=2))
