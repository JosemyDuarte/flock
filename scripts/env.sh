# Source this to build with the project-local toolchain installed in .toolchain/.
#   source scripts/env.sh && ./gradlew assembleDebug
_root="$(cd "$(dirname "${BASH_SOURCE[0]:-$0}")/.." && pwd)"
export JAVA_HOME="$_root/.toolchain/jdk/Contents/Home"
export ANDROID_HOME="$_root/.toolchain/sdk"
export PATH="$JAVA_HOME/bin:$ANDROID_HOME/platform-tools:$PATH"
unset _root
