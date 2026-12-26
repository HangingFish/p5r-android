#pragma once
#include <algorithm>
#include <filesystem>
#include <fstream>
#include <string>
#include <vector>

namespace nx {

// mods/order.txt: one mod folder name per line, lowest priority first (written by the launcher's Mods screen).
inline std::vector<std::string> read_mod_order(const std::filesystem::path& mods_root) {
    std::vector<std::string> order;
    std::ifstream file(mods_root / "order.txt");
    for (std::string line; std::getline(file, line);) {
        if (!line.empty() && line.back() == '\r') line.pop_back();
        if (!line.empty()) order.push_back(line);
    }
    return order;
}

// Position in the list. Mods that are not listed come after all listed ones.
inline long mod_rank(const std::vector<std::string>& order, const std::filesystem::path& mod_dir) {
    const auto name = mod_dir.filename().u8string();
    return std::find(order.begin(), order.end(), std::string(name.begin(), name.end())) - order.begin();
}

}  // namespace nx
