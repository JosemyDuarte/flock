#!/usr/bin/env bash
# Scaffolds a new Flock screen and registers it.
#   scripts/new-screen.sh <id> <ClassPrefix> "<Title>"
#   scripts/new-screen.sh weather Weather "Weather"
# Creates src/main/java/dev/chemi/flock/<id>/<ClassPrefix>Screen.kt and appends it to SCREENS.
set -euo pipefail

if [[ $# -ne 3 ]]; then
    echo "usage: $0 <id> <ClassPrefix> \"<Title>\"" >&2
    exit 2
fi
id="$1"
prefix="$2"
title="$3"
if [[ ! "$id" =~ ^[a-z][a-z0-9]*$ ]]; then
    echo "id must be lowercase letters and digits, starting with a letter: it is the package name and the storage key" >&2
    exit 2
fi
if [[ ! "$prefix" =~ ^[A-Z][A-Za-z0-9]*$ ]]; then
    echo "ClassPrefix must be UpperCamelCase" >&2
    exit 2
fi

root="$(cd "$(dirname "$0")/.." && pwd)"
src="$root/src/main/java/dev/chemi/flock"
registry="$src/Screens.kt"
dir="$src/$id"
file="$dir/${prefix}Screen.kt"

if [[ -e "$dir" ]]; then
    echo "$dir already exists" >&2
    exit 1
fi
if grep -q "\"$id\"" "$src"/*/*Screen.kt; then
    echo "a screen already uses the id \"$id\"" >&2
    exit 1
fi

mkdir -p "$dir"
cat > "$file" <<KOTLIN
package dev.chemi.flock.$id

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import dev.chemi.flock.Screen
import dev.chemi.flock.Update
import dev.chemi.flock.ui.Heading
import dev.chemi.flock.ui.SwitchRow
import dev.chemi.flock.ui.burnInDrift
import kotlinx.serialization.Serializable

/** Everything the $title screen keeps across restarts. */
@Serializable
data class ${prefix}State(val big: Boolean = true)

object ${prefix}Screen : Screen<${prefix}State>("$id", "$title", ${prefix}State(), ${prefix}State.serializer()) {

    @Composable
    override fun Content(state: ${prefix}State, update: Update<${prefix}State>, settingsOpen: Boolean) {
        Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
            Text(
                "$title",
                color = Color.White,
                style = if (state.big) MaterialTheme.typography.displayLarge else MaterialTheme.typography.titleLarge,
                modifier = Modifier.burnInDrift(),
            )
        }
    }

    @Composable
    override fun Settings(state: ${prefix}State, update: Update<${prefix}State>) {
        Column {
            Heading("Text")
            SwitchRow("Big", state.big) { on -> update { it.copy(big = on) } }
        }
    }
}
KOTLIN

# Register: import after the last screen import, entry before the closing paren of SCREENS.
python3 - "$registry" "$id" "$prefix" <<'PY'
import sys, re
path, id_, prefix = sys.argv[1:]
s = open(path).read()
imp = f"import dev.chemi.flock.{id_}.{prefix}Screen\n"
imports = re.findall(r"^import .*\n", s, re.M)
s = s.replace(imports[-1], imports[-1] + imp, 1) if imports else s
lines = sorted(re.findall(r"^import .*\n", s, re.M))
start = s.index(re.findall(r"^import .*\n", s, re.M)[0])
end = start + sum(len(l) for l in re.findall(r"^import .*\n", s, re.M))
s = s[:start] + "".join(lines) + s[end:]
s = re.sub(r"(val SCREENS: List<Screen<\*>> = listOf\(\n(?:    .*\n)*?)\)", lambda m: m.group(1) + f"    {prefix}Screen,\n)", s, count=1)
open(path, "w").write(s)
PY

echo "Created $file and added ${prefix}Screen to Screens.kt."
echo "Next: build its Content and Settings, then run ./gradlew assembleDebug testDebugUnitTest ktlintCheck"
