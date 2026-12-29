<p align="center"><img src="pictures/banner.webp" width="100%" alt="Palmwright, a coding agent that runs on your phone. A phone shows the lines that the agent changed in a file."></p>

<p align="center">
<a href="#models">Models</a> &nbsp;·&nbsp;
<a href="#how-it-works">How it works</a> &nbsp;·&nbsp;
<a href="#build-it">Build it</a> &nbsp;·&nbsp;
<a href="docs/engine.md">Engine</a>
</p>

Palmwright is an Android app with a coding agent inside. It reads your files, changes them, runs commands and shows you what it did. The model can run on the phone's own AI chip, so your code need not leave the device. It needs no root, no account and no server of ours.

<p align="center"><img src="pictures/demo.webp" width="340" alt="A snake game ends when the snake hits the edge. A person asks for the snake to come out on the other side. The agent reads the file, changes it and says so. The game runs again, and now the snake goes through the edges."></p>

The model here is Qwen3.5 4B. The 20 seconds in which it works are shown at four times the speed, and pauses are cut. It was recorded in an emulator, with the model on a PC held to the 15.7 tokens a second that it writes on a Snapdragon tablet. How fast it reads there is an estimate.

The agent is [opencode](https://github.com/anomalyco/opencode) with all its tools. Around it are a small Linux system for its commands and an app made for a small screen.

<p align="center"><img src="pictures/screens.webp" width="88%" alt="Three phones. The list of models with a download at 38%. A question whether the agent may run a command. A terminal with git and Python."></p>

## What it needs

* Android 12 or newer on a 64-bit ARM processor, and about 600 MB of storage.
* A model, either of these:
  * **On the device.** For Snapdragon chips with a Hexagon V73: 8 Gen 2, 8s Gen 3 and 7+ Gen 3. So far only an 8s Gen 3 with 12 GB of memory has been tried.
  * **On another computer.** Any phone can use llama.cpp, Ollama, vLLM, LM Studio or a paid service. Enter the address under Settings, Model.

There is no ready APK yet. To [build it](#build-it) takes about ten minutes.

> [!IMPORTANT]
> The agent runs commands without asking, unless you turn on "Ask first". They see only the app's own files, but they can use the network.

## Models

The app gets these from Hugging Face. They are the public files as they are, each at a fixed commit and checked against its SHA-256. A download goes on while you use other apps, and picks up where it was after a break.

| Model | Download | Tokens a second | Coding tasks passed | Good for |
| --- | ---: | ---: | ---: | --- |
| **Qwen3.5 4B** | 2.6 GB | 15.7 | 9 of 9 | Work that has to be right |
| **LFM3 1.7B** | 1.0 GB | 38 | 11 of 14 | Quick, small jobs |
| **Qwen3.5 2B** | 1.2 GB | 32.6 | 21 of 24, on a PC | Small changes |

Speeds are from the NPU of a Snapdragon 8s Gen 3. The tasks are six small ones, such as to rename a function in two files, some of them repeated. The 2B did them with the same file on a PC, not yet on a tablet. A small model can say that it is done when it is not, so look at the changes.

LFM3 has a licence of its own. It does not cover commercial use by companies with a yearly revenue of 10 million dollars or more.

## How it works

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="pictures/how-dark.svg">
  <img src="pictures/how-light.svg" width="100%" alt="On the phone, the app talks to opencode in a small Linux system, and that to llama.cpp on the Hexagon NPU. The web and a model on another computer are optional.">
</picture>

The app starts opencode's server inside the Linux system, and the server starts the agent's commands there too. So the agent, the file list and the terminal all see the same paths. A small bridge sits between opencode and the engine. It loads the model when you start to write, says how far it is, and frees the memory when you leave.

| Part | Where | What it does |
| --- | --- | --- |
| App | `app/` | Kotlin and Compose. Threads, files, changes, terminal, settings |
| Server | `server/main.ts` | opencode's own server without its terminal interface, compiled with Bun for Android |
| Bridge | `server/gateway.ts` | Between opencode and the engine: chat format, tool calls, progress |
| Plugin | `server/plugins/pocket.ts` | Cuts opencode's instructions down for a small model, and stops it when it goes round in circles |
| Linux | `linux/build.sh`, `native/enter.c` | Alpine 3.25 with bash, git, Python, Node and ripgrep, entered with proot |
| Engine | `native/snapdragon.sh`, `run/Snapdragon.kt` | llama.cpp's server with a patch for the Hexagon V73 |

[More about the engine](docs/engine.md): its protocol, how to plug in one of your own, and how long threads stay fast.

### Other apps can use the model too

Turn it on under Settings, Other apps. They find the usual chat API at `http://127.0.0.1:4180/v1` and need the key that is shown there. Nothing outside the device can reach it.

## Build it

It takes a Linux computer with Docker, Python 3, JDK 17 or newer, the Android SDK, an Android NDK and Bun 1.4.4.

```sh
tools/setup.sh                      # opencode, Bun, proot, word list
linux/build.sh                      # the Linux system
(cd server && bun build.ts arm64)   # the server, x64 for an emulator
NDK=PATH native/build.sh            # the launcher, puts all in place
native/snapdragon.sh                # the engine, may be left out
./gradlew :app:assembleArm64Release
```

An APK is signed with the debug key of the computer that built it. One from elsewhere cannot replace it without losing its threads.

<details>
<summary>Tests</summary>

```sh
(cd server && bun test)             # the bridge, the plugin, the tokenizer
./test-ui.sh                        # uses the app in an emulator
```

The second needs a stand-in for the engine on the computer: `bun server/engine-llama.ts 4190 http://127.0.0.1:4191`, with llama.cpp's server and any Qwen3.5 model at port 4191. It keeps every answer and gives it again.

</details>

## Licence

Palmwright's own code is under the [MIT licence](LICENSE). An APK also contains programs under other licences, the GPL among them, see [THIRD_PARTY.md](THIRD_PARTY.md).

This is an independent project. The makers of opencode, Qualcomm and the makers of the models have nothing to do with it. Web search uses Exa, without an account up to a limit and further with a key of your own.
