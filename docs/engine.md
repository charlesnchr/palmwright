# The engine and long threads

How the app talks to the program that runs the model, and what keeps a long thread fast.

## An engine of your own

The app includes [MediaTek NPU Engine](https://github.com/charlesnchr/mediatek-npu-engine) for Qwen4 35B on the Dimensity 9500 (`run/Dimensity.kt`) and llama.cpp for the smaller models (`run/Llama.kt`). A Dimensity 9500 has both, and `gateway.ts` sends each question to the one that has the model. The other one then leaves, because there is no memory for two.

An engine is any program that listens on the device and speaks the few lines below. To use your own, enter its address under Settings.

## The engine's protocol

One line each way over TCP on the phone itself, see `server/gateway.ts`:

```
> ENGINE1 secret                 < HELLO {"model": ..., "context": ...}
> GEN most shared t=1 p=0.95 k=20 id id ...
                                  < READ done total | WORDS id id ... | DONE stop|length|loop|stopped {...} | FAIL why
> STOP
> WAKE                              < LOAD seconds usual
> REST seconds                      the engine may leave after so long without a question
> ROOM mib                          it leaves this much of the phone's memory to other apps
```

An engine that speaks the chat API itself adds `"chat"` and `"key"` to its `HELLO`. Then there is no `GEN`, but:

```
> HOLD model                       < LOAD seconds usual | READY | FAIL why
> FREE                             the question is answered
```

`t`, `p`, `k`, `m` and `a` are temperature, top-p, top-k, min-p and presence penalty. Without them the engine always takes the most likely word. The app sends what Qwen4's makers recommend, 1, 0.95 and 20 with thinking and 0.7, 0.8 and 20 without, unless the request names others. It leaves out their presence penalty of 1.5 without thinking, because code has to repeat its names.

To ask an engine inside the app from a computer, for tests: `adb shell setprop debug.palmwright "4290 SECRET"` before the app starts, or `debug.palmwright.big` for the one on a Dimensity. Then it listens there.

The engine leaves after ten minutes without a question and loads again when one comes, or when the user starts to type (`WAKE`). When the app goes out of sight it asks for 3,000 MiB for other apps and not 1,500, and unless an agent is working the engine leaves after 45 seconds, or 180 if the display went off. See `rest` in `App.kt`. Qwen4 35B takes about 15 seconds to load, and the small models 1 to 8.

## Long threads

The engine holds one thread and keeps up to 12 others in files, so that going back to one takes a second or two. It finds them by their text, and the app need not say which one it means.

A thread holds 32,768 tokens. opencode writes a summary at 20,768 and goes on from it with the last 3,000. `pocket.ts` gives the summary the same shortened instructions as the chat, so the engine reads only what is new. A file is read in parts of 160 lines, because opencode's own 2,000 can fill half a thread.

A small model can go round in circles. `pocket.ts` refuses a call that cannot give anything new since the user's last message, answers with advice, and after five of them tells the model to stop and report. When the engine ends a reply because it repeats itself (`DONE loop`), the bridge puts a mark behind the call (`CUT` in `parse.ts`). Such a call is not made, so no half file is written, and the chat keeps the repeated part once. After three of them the model has to stop and report.

## How long a reply took

The app adds a line for every answer to `turns.log`: how many tokens the chat has, how many the engine still knew (`kept`), how many it wrote, and the milliseconds to load, read and write. It holds only numbers.

```sh
adb shell cat /sdcard/Android/data/app.palmwright/files/turns.log
```

llama.cpp gets the chat format in `server/qwen3.5.jinja` for Qwen3.5. The one in the model takes the thoughts out of earlier answers when the user writes again, and the engine then had to read the whole last turn a second time.
