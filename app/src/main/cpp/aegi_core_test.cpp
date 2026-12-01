#include "aegi_core.h"
#include <cassert>
#include <string>

int main() {
    const std::string sample =
        "[Script Info]\r\nPlayResX: 1920\r\nPlayResY: 1080\r\n"
        "[Events]\r\nFormat: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text\r\n"
        "Dialogue: 0,0:00:01.00,0:00:02.00,Default,,0,0,0,,{\\an8}Hello\r\n"
        "Comment: 0,0:00:02.00,0:00:03.00,Default,,0,0,0,,note\r\n";
    const auto summary = aegi::summarizeAss(sample);
    assert(summary.dialogueCount == 1);
    assert(summary.commentCount == 1);
    assert(summary.playResX == 1920);
    assert(summary.playResY == 1080);
    return 0;
}
