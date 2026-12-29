#pragma once
#include <xrslam/xrslam.h>
// Offline-only build. Do not compile the upstream HTTP localization client.
namespace xrslam {
class Localizer {
public:
    explicit Localizer(std::shared_ptr<Config>) {}
    Pose transform(const Pose& p) const { return p; }
    bool is_initialized() const { return false; }
    void query_frame() {}
    void query_localization(std::shared_ptr<Image>,Pose) {}
};
}
