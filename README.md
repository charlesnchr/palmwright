<p align="center"><img src="pictures/banner.webp" width="100%" alt="Palmwright, a coding agent that runs on your phone. A phone shows the lines that the agent changed in a file."></p>

<p align="center">
<a href="https://github.com/charlesnchr/palmwright/releases/latest"><b>Download the APK</b></a> &nbsp;·&nbsp;
<a href="#will-it-run-on-my-phone">Check your phone</a> &nbsp;·&nbsp;
<a href="#models">Models</a> &nbsp;·&nbsp;
<a href="#how-it-works">How it works</a> &nbsp;·&nbsp;
<a href="#build-it">Build it</a> &nbsp;·&nbsp;
<a href="docs/engine.md">Engine</a>
</p>

Palmwright is a coding agent for Android. Ask it to change how a game works, and it can find the right file, edit it and run the tests. You can inspect the diff and run commands in the same project.

After you download a model, you can work in airplane mode. No root, account or server required. On a Dimensity 9500, Palmwright runs Qwen4 35B with [MediaTek NPU Engine](https://github.com/charlesnchr/mediatek-npu-engine). Smaller models run on the CPU or on supported Snapdragon NPUs.

<p align="center"><img src="pictures/demo.webp" width="340" alt="A snake game ends when the snake hits the edge. A person asks for the snake to come out on the other side. The agent reads the file, changes it and says so. The game runs again, and now the snake goes through the edges."></p>

The model here is Qwen3.5 4B. The 20 seconds in which it works are shown at four times the speed, and pauses are cut. It was recorded in an emulator, with the model on a PC held to the 15.7 tokens a second that it writes on a Snapdragon tablet. How fast it reads there is an estimate.

The agent is [opencode](https://github.com/anomalyco/opencode) with all its tools. Around it are a small Linux system for its commands and an app made for a small screen. Answers come with tables, code and formulas: LaTeX is drawn while the model still writes it, also without a network.

<p align="center"><img src="pictures/screens.webp" width="88%" alt="Three phones. The list of models, with the 35B at 62% of its download. A question whether the agent may run a command. A terminal with git and Python."></p>

## Get it

1. Download the APK from [the latest release](https://github.com/charlesnchr/palmwright/releases/latest) on your phone and open it. Android asks once whether your browser may install apps.
2. Start Palmwright and tap **Get a model**.
3. Tap **New thread** and say what you want.

Allow about 600 MB for the app in addition to the [model download](#models). Palmwright is not on Google Play.

> [!IMPORTANT]
> By default the agent can edit files and run commands without asking. Turn on **Ask first** in Settings before starting a thread if you want to approve changes. Commands can use the network even when the model runs locally.

## Will it run on my phone?

Palmwright needs **Android 12 or newer and a 64-bit ARM processor**. Open **Get a model** to see what the app offers on your device.

| Device | What to try |
|---|---|
| OPPO Find X9 Pro, 16 GB | Qwen4 35B on the Dimensity 9500 NPU. This is the phone used for the 35B results. The download is 19.8 GB. |
| Other Dimensity 9500 phones | The OPPO Find X9, vivo X300 and X300 Pro, OnePlus Ace 6 Ultra and HONOR Magic8 Pro Air use the same chip. These phones are untested. Check the [exact variants](https://github.com/charlesnchr/mediatek-npu-engine#which-phones-can-run-it). |
| Snapdragon 8 Gen 2, 8s Gen 3 or 7+ Gen 3 | The smaller models can use the Hexagon V73 NPU. Tested on an HONOR MagicPad2 tablet (8s Gen 3). Palmwright falls back to the CPU if the NPU fails. |
| Other compatible devices | Start with Qwen3.5 2B on the CPU. It takes a 1.2 GB download. |

For 35B, Palmwright checks for `MT6993` and warns if the device has less than 12 GB of RAM. A matching chip alone doesn't guarantee that the phone's driver will run the model. [Report your device](https://github.com/charlesnchr/palmwright/issues/new?template=phone.yml) whether it worked or failed.

## Models

The app fetches them from Hugging Face ([35B](https://huggingface.co/charlesnchr/Qwen4-35B-A3B-Dimensity-9500), [4B](https://huggingface.co/charlesnchr/Qwen3.5-4B-Agent-GGUF)), each at a fixed commit and checked against its SHA-256. A download goes on while you use other apps, and picks up where it was after a break.

| Model | Download | Dimensity 9500 | Snapdragon NPU | Any phone's CPU | Coding tasks passed |
| --- | ---: | ---: | ---: | ---: | ---: |
| **Qwen4&nbsp;35B** | 19.8 GB | 16 to 66 | - | - | 12 of 12 |
| **Qwen3.5&nbsp;4B** | 2.6 GB | - | 15.7 | 5 | 9 of 9 |
| **Qwen3.5&nbsp;2B** | 1.2 GB | - | 32.6 | 16 | 21 of 24 |
| **LFM3&nbsp;1.7B** | 1.0 GB | - | 38 | 18 | 11 of 14 |

The middle columns are tokens a second. The tasks are six small ones, such as to rename a function in two files, some of them repeated. A small model can say that it is done when it is not, so look at the changes.

The 35B engine reached 66 tokens/s on short Python tasks with 7 to 8 GB free, 33 on open questions and 16 to 20 in long chats. [See the benchmarks](https://github.com/charlesnchr/mediatek-npu-engine#results). The Snapdragon figures come from the MagicPad2. The CPU figures use four threads on the Find X9 Pro. On the CPU the 4B model reads about 33 prompt tokens/s, so the first reply in a thread can take a while.

LFM3 has a licence of its own. It does not cover commercial use by companies with a yearly revenue of 10 million dollars or more.

The app can also use a model on another computer, through llama.cpp, Ollama, vLLM, LM Studio or a paid service. Enter the address under Settings, Model.

## How it works

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="pictures/how-dark.svg">
  <img src="pictures/how-light.svg" width="100%" alt="On the phone, the app talks to opencode in a small Linux system, and that to the engine: MediaTek NPU Engine on a Dimensity 9500, or llama.cpp on a Hexagon NPU or the CPU. The web and a model on another computer are optional.">
</picture>

The app starts opencode's server inside the Linux system, and the server starts the agent's commands there too. So the agent, the file list and the terminal all see the same paths. A small bridge sits between opencode and the engine. It loads the model when you start to write, says how far it is, and frees the memory when you leave.

| Part | Where | What it does |
| --- | --- | --- |
| App | `app/` | Kotlin and Compose. Threads, files, changes, terminal, settings |
| Server | `server/main.ts` | opencode's own server without its terminal interface, compiled with Bun for Android |
| Bridge | `server/gateway.ts` | Between opencode and the engine: chat format, tool calls, progress |
| Plugin | `server/plugins/pocket.ts` | Cuts opencode's instructions down for a small model, and stops it when it goes round in circles |
| Linux | `linux/build.sh`, `native/enter.c` | Alpine 3.25 with bash, git, Python, Node and ripgrep, entered with proot |
| Engine, Dimensity | `native/dimensity.sh`, `run/Dimensity.kt` | [MediaTek NPU Engine](https://github.com/charlesnchr/mediatek-npu-engine) for Qwen4 35B |
| Engine, all others | `native/llama.sh`, `run/Llama.kt` | llama.cpp's server for the CPU, and with a patch for the Hexagon V73 |

[More about the engine](docs/engine.md): its protocol, how to plug in one of your own, and how long threads stay fast.

### Other apps can use the model too

Turn it on under Settings, Other apps. They find the usual chat API at `http://127.0.0.1:4180/v1` and need the key that is shown there. Nothing outside the device can reach it.

## Build it

It takes a Linux computer with Docker, Python 3, [uv](https://docs.astral.sh/uv/), JDK 17 or newer, the Android SDK, an Android NDK and Bun 1.4.4, and about 15 minutes.

```sh
tools/setup.sh                      # opencode, Bun, proot, word list
linux/build.sh                      # the Linux system
(cd server && bun build.ts arm64)   # the server, x64 for an emulator
NDK=PATH native/build.sh            # the launcher, puts all in place
native/llama.sh                     # llama.cpp for the CPU and for Snapdragons
NDK=PATH native/dimensity.sh        # the engine for the Dimensity 9500, may be left out
./gradlew :app:assembleArm64Release
```

Your APK is signed with the debug key of your computer, so it cannot replace one from the releases without losing its threads.

<details>
<summary>Tests</summary>

```sh
(cd server && bun test)             # the bridge, the plugin, the tokenizer
./test-ui.sh                        # uses the app in an emulator
```

The second needs a stand-in for the engine on the computer: `bun server/engine-llama.ts 4190 http://127.0.0.1:4191`, with llama.cpp's server and any Qwen3.5 model at port 4191. It keeps every answer and gives it again.

</details>

## Licence

Palmwright's own code is under the [MIT licence](LICENSE). An APK also contains programs under other licences, the GPL among them, see [THIRD_PARTY.md](THIRD_PARTY.md). Every release has their source in `gpl-sources.tar`.

This is an independent project. The makers of opencode, MediaTek, Qualcomm and the makers of the models have nothing to do with it. Web search uses Exa, without an account up to a limit and further with a key of your own.
