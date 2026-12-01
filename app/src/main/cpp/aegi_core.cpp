#include "aegi_core.h"
#include <algorithm>
#include <cctype>
#include <sstream>

namespace {
std::string trim(std::string value) {
    auto notSpace = [](unsigned char c) { return !std::isspace(c); };
    value.erase(value.begin(), std::find_if(value.begin(), value.end(), notSpace));
    value.erase(std::find_if(value.rbegin(), value.rend(), notSpace).base(), value.end());
    return value;
}

int parsePositiveInt(const std::string& value) {
    try {
        const int parsed = std::stoi(trim(value));
        return parsed > 0 ? parsed : 0;
    } catch (...) {
        return 0;
    }
}
}

namespace aegi {
AssSummary summarizeAss(const std::string& source) {
    AssSummary result;
    std::istringstream input(source);
    std::string line;
    bool inScriptInfo = false;
    bool inEvents = false;

    while (std::getline(input, line)) {
        if (!line.empty() && line.back() == '\r') line.pop_back();
        const std::string clean = trim(line);
        if (clean.empty()) continue;
        if (clean.front() == '[' && clean.back() == ']') {
            inScriptInfo = clean == "[Script Info]";
            inEvents = clean == "[Events]";
            continue;
        }
        if (inScriptInfo) {
            auto separator = clean.find(':');
            if (separator == std::string::npos) separator = clean.find('=');
            if (separator != std::string::npos) {
                const auto key = trim(clean.substr(0, separator));
                const auto value = clean.substr(separator + 1);
                if (key == "PlayResX") result.playResX = parsePositiveInt(value);
                if (key == "PlayResY") result.playResY = parsePositiveInt(value);
            }
        }
        if (inEvents) {
            if (clean.rfind("Dialogue:", 0) == 0) ++result.dialogueCount;
            else if (clean.rfind("Comment:", 0) == 0) ++result.commentCount;
        }
    }
    return result;
}

std::string summaryToText(const AssSummary& summary) {
    return "dialogue=" + std::to_string(summary.dialogueCount) +
           ";comment=" + std::to_string(summary.commentCount) +
           ";playResX=" + std::to_string(summary.playResX) +
           ";playResY=" + std::to_string(summary.playResY);
}
}
