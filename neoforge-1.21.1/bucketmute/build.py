"""Build the Velocity 4 side of BucketMute from the same dependency cache as SvoCraft."""
import json
import os
from pathlib import Path
import subprocess
from tempfile import TemporaryDirectory
from zipfile import ZipFile, ZipInfo, ZIP_DEFLATED

module = Path(__file__).resolve().parent
source = module / "src/main"
dependencies = module.parents[1] / "game-suite/build/deps"
output = module / "build"
output.mkdir(exist_ok=True)
descriptor = json.loads((source / "resources/velocity-plugin.json").read_text("utf8"))
target = output / f"bucketmute-velocity-{descriptor['version']}.jar"
stdlib, = (dependencies / "kff").glob("kotlin-stdlib-[0-9]*.jar")
compiler = os.pathsep.join(map(str, sorted((dependencies / "compiler").glob("*.jar"))))
classpath = os.pathsep.join(map(str, (dependencies / "velocity4/velocity.jar", stdlib,
                                      dependencies / "compiler/annotations-13.0.jar")))
with TemporaryDirectory(dir=output) as temp:
    classes = Path(temp)
    subprocess.run(["java", "-XX:ActiveProcessorCount=4", "-Xmx1g", "-cp", compiler,
                    "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler", "-no-stdlib", "-no-reflect",
                    "-jvm-target", "21", "-module-name", "bucketmute", "-classpath", classpath,
                    "-d", classes, *sorted((module / "src").rglob("*.kt"))], check=True)
    subprocess.run(["java", "-cp", os.pathsep.join((temp, classpath)),
                    "dev.baechka.BucketMute.MuteStoreTestKt"], check=True)
    with ZipFile(stdlib) as library:
        contents = {name: library.read(name) for name in library.namelist()
                    if not name.endswith(("/", "module-info.class", "MANIFEST.MF"))}
    for folder in (classes, source / "resources"):
        for path in folder.rglob("*"):
            if path.is_file() and not path.name.startswith("MuteStoreTest"):
                contents[path.relative_to(folder).as_posix()] = path.read_bytes()
    contents["META-INF/LICENSE-BucketMute"] = (module.parent / "src/main/resources/META-INF/LICENSE-BucketMute").read_bytes()
    with ZipFile(target.with_suffix(".tmp"), "w") as archive:
        for name, data in sorted(contents.items()):
            archive.writestr(ZipInfo(name), data, compress_type=ZIP_DEFLATED)
    target.with_suffix(".tmp").replace(target)
    print(target)
