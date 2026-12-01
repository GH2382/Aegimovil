#pragma once
#include <string>

namespace aegi {
struct AssSummary {
    int dialogueCount = 0;
    int commentCount = 0;
    int playResX = 0;
    int playResY = 0;
};

AssSummary summarizeAss(const std::string& source);
std::string summaryToText(const AssSummary& summary);
}
