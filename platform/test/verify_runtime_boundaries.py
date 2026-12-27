"""Check Java module boundaries, naming and packaged MyBatis resources."""

import argparse
from pathlib import Path
import re
import zipfile


PLATFORM = Path(__file__).resolve().parents[1]
SOURCE = PLATFORM / "src/main/java"
IMPORT = re.compile(r"^import\s+(?:static\s+)?([\w.*]+);", re.MULTILINE)
RECORD = re.compile(r"\brecord\s+([A-Z]\w*)(?:<[^>]+>)?\s*\(")
FEATURES = {
    "identity": set(),
    "catalog": {"identity"},
    "device": {"identity"},
    "runtime": {"identity", "catalog", "device"},
    "archive": {"identity", "device", "runtime"},
    "workbench": {"runtime", "archive"},
}
LAYERS = {
    "controller": ("Controller",),
    "application.command": ("Command",),
    "application.converter": ("Converter",),
    "application.service": ("Service",),
    "application.service.impl": ("ServiceImpl",),
    "domain.policy": ("Policy",),
    "domain.repository": ("Repository",),
    "infrastructure.repository.impl": ("RepositoryImpl", "QueryImpl"),
    "infrastructure.mapper": ("Mapper",),
    "infrastructure.entity": ("DO",),
    "model.dto": ("DTO",),
    "model.record": ("Record",),
    "model.request": ("Request",),
    "model.response": ("Response",),
}
COMPONENTS = {
    "Controller": "controller",
    "RestController": "controller",
    "Service": "application.service.impl",
    "Repository": "infrastructure.repository.impl",
    "Mapper": "infrastructure.mapper",
}


def verify_source(source):
    package = ".".join(source.relative_to(SOURCE).parts[:-1])
    code = source.read_text(encoding="utf-8")
    assert f"package {package};" in code, source
    for name in RECORD.findall(code):
        assert name == source.stem, f"Move {name} into a separate file in {package}"
        assert name.endswith(("Record", "Request", "Response", "Command", "DTO", "DO")), source

    module, _, layer = package.removeprefix("agentship.platform.").partition(".")
    assert module not in ("git", "run", "config") and layer != "transport", source
    for annotation in re.findall(r"^@(\w+)", code, re.MULTILINE):
        if annotation in COMPONENTS:
            assert layer == COMPONENTS[annotation], source
    if layer in LAYERS:
        assert source.stem.endswith(LAYERS[layer]), source
    if layer == "application.service":
        assert f"interface {source.stem}" in code, source
    if layer == "application.service.impl":
        assert " implements " in code, source

    for dependency in IMPORT.findall(code):
        edge = source, dependency
        assert not dependency.startswith(("agentship.platform.git.", "org.springframework.jdbc.")), edge
        if package.startswith("agentship.worker"):
            assert not dependency.startswith("agentship.platform."), edge
        if layer.startswith("domain"):
            own = f"agentship.platform.{module}."
            assert dependency.startswith(("java.", own + "domain.", own + "model.", "agentship.platform.shared.")), edge
        if layer.startswith(("application", "controller", "api")):
            assert not dependency.startswith(("org.apache.ibatis.", "org.mybatis.")), edge
            assert ".infrastructure." not in dependency, edge
        if layer == "controller":
            assert ".service.impl." not in dependency, edge
        if dependency.startswith("agentship.platform."):
            target, _, path = dependency.removeprefix("agentship.platform.").partition(".")
            if module in FEATURES and target in FEATURES and target != module:
                assert path.startswith("api."), edge
                assert target in FEATURES[module], edge


def verify(jar):
    sources = list(SOURCE.rglob("*.java"))
    for source in sources:
        verify_source(source)

    with zipfile.ZipFile(jar) as package:
        classes = set(package.namelist())
    prefix = "BOOT-INF/classes/"
    assert any(name.startswith("BOOT-INF/lib/mybatis-3.") for name in classes)
    expected = {prefix + source.relative_to(SOURCE).with_suffix(".class").as_posix() for source in sources}
    actual = {name for name in classes if name.startswith(prefix + "agentship/")
              and name.endswith(".class") and "$" not in name}
    assert expected == actual, expected ^ actual
    mappers = [name for name in classes if name.startswith(prefix + "agentship/") and name.endswith("Mapper.class")]
    assert mappers
    for mapper in mappers:
        feature, folder, kind, name = mapper.removeprefix(prefix + "agentship/platform/").split("/")
        assert (folder, kind) == ("infrastructure", "mapper"), mapper
        assert f"{prefix}mapper/{feature}/{name.removesuffix('.class')}.xml" in classes, mapper
    for name in ("runtime/controller/WorkerJobController.class",
                 "archive/controller/ArtifactArchiveController.class",
                 "workbench/controller/RunDashboardController.class"):
        assert prefix + "agentship/platform/" + name in classes, name
    print(f"PASS package boundaries, record names, {len(sources)} Java files and {len(mappers)} packaged mappers")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--jar", type=Path, default=PLATFORM / "target/agentship-platform-0.1.0-SNAPSHOT.jar")
    verify(parser.parse_args().jar)
