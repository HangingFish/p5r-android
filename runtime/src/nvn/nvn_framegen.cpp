// Frame generation (NX_FRAMEGEN=1): a picture halfway between the last two real frames is computed and shown first,
// so a 30 fps game is shown at 60. Engine: win-fg (winfg/, MIT, The412Banner), optical flow from AMD FidelityFX FSR3
// (MIT), with this fork's synthesis pass (winfg/glsl/). The generated picture goes through the present pass like a real
// one, so touch controls and overlays are drawn on top of it, not interpolated.
//
// Under the GPU lock, on the presenting thread. Nothing here waits for the GPU except a resize or an off switch.
#include <cstdlib>

#include "nvn_vk.h"
#include "platform.h"
#include "winfg/framegen.hpp"

namespace nx::nvn {

using namespace nx::vk;

VkQueue vk_queue();  // nvn_vk.cpp
uint32_t vk_queue_family();

bool framegen_enabled() {
    const char* e = std::getenv("NX_FRAMEGEN");
    return e && e[0] == '1';
}

namespace {

struct Fg {
    winfg::DeviceDispatch dd;
    winfg::InstanceDispatch id;
    winfg::FrameGen engine;
    bool started = false, failed = false;
    int quality = -1;
    GpuImage frame[2];  // the previous and the current real frame, as raw bytes
    GpuImage out;       // what the engine writes; .view samples it for the present pass
    VkImageView out_storage = VK_NULL_HANDLE;
    VkFormat source_format = VK_FORMAT_UNDEFINED;
    int cur = 0;
    bool have_prev = false;
    uint64_t last_ns = 0, interval_ns = 33'333'333;
} fg;

int quality_setting() {  // NX_FRAMEGEN_QUALITY: 0 quality, 1 balanced (default), 2 light
    const char* e = std::getenv("NX_FRAMEGEN_QUALITY");
    return e && e[0] >= '0' && e[0] <= '2' ? e[0] - '0' : 1;
}

winfg::Config config_for(int quality) {
    winfg::Config c;
    c.model = 4;    // motion both ways, with occlusion
    c.gmMode = 2;   // no global-motion pre-pass: it read buffers back on the CPU and measured no better
    c.perfPreset = quality;
    c.sanitize();
    return c;
}

bool start() {
    if (fg.started) return true;
    if (fg.failed) return false;
#define D(n) fg.dd.n = p_vk##n
    D(AllocateDescriptorSets); D(AllocateMemory); D(BindBufferMemory); D(BindImageMemory); D(CmdBindDescriptorSets);
    D(CmdBindPipeline); D(CmdClearColorImage); D(CmdCopyImage); D(CmdDispatch); D(CmdPipelineBarrier); D(CreateBuffer);
    D(CreateComputePipelines); D(CreateDescriptorPool); D(CreateDescriptorSetLayout); D(CreateImage); D(CreateImageView);
    D(CreatePipelineLayout); D(CreateSampler); D(CreateShaderModule); D(DestroyBuffer); D(DestroyDescriptorPool);
    D(DestroyDescriptorSetLayout); D(DestroyImage); D(DestroyImageView); D(DestroyPipeline); D(DestroyPipelineLayout);
    D(DestroySampler); D(DestroyShaderModule); D(DeviceWaitIdle); D(FreeMemory); D(GetBufferMemoryRequirements);
    D(GetImageMemoryRequirements); D(MapMemory); D(ResetDescriptorPool); D(UnmapMemory); D(UpdateDescriptorSets);
#undef D
    fg.id.GetPhysicalDeviceMemoryProperties = p_vkGetPhysicalDeviceMemoryProperties;
    if (!fg.engine.init(&fg.dd, &fg.id, vk_physical(), vk_device(), vk_queue_family(), vk_queue())) {
        fg.failed = true;
        log("framegen: the engine did not start; frames are shown as they are");
        return false;
    }
    fg.quality = quality_setting();
    fg.engine.configure(config_for(fg.quality));
    return fg.started = true;
}

VkImageView make_view(VkImage img, VkFormat f, VkImageUsageFlags usage) {
    VkImageViewUsageCreateInfo u{VK_STRUCTURE_TYPE_IMAGE_VIEW_USAGE_CREATE_INFO};
    u.usage = usage;
    VkImageViewCreateInfo vi{VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO};
    vi.pNext = &u, vi.image = img, vi.viewType = VK_IMAGE_VIEW_TYPE_2D, vi.format = f;
    vi.subresourceRange = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};
    VkImageView v = VK_NULL_HANDLE;
    return p_vkCreateImageView(vk_device(), &vi, nullptr, &v) == VK_SUCCESS ? v : VK_NULL_HANDLE;
}

bool make_image(GpuImage& g, VkFormat f, uint32_t w, uint32_t h, VkImageUsageFlags usage, VkImageCreateFlags flags) {
    VkDevice d = vk_device();
    VkImageCreateInfo ci{VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO};
    ci.flags = flags, ci.imageType = VK_IMAGE_TYPE_2D, ci.format = f, ci.extent = {w, h, 1};
    ci.mipLevels = 1, ci.arrayLayers = 1, ci.samples = VK_SAMPLE_COUNT_1_BIT, ci.tiling = VK_IMAGE_TILING_OPTIMAL;
    ci.usage = usage;
    g = GpuImage{};
    if (p_vkCreateImage(d, &ci, nullptr, &g.image) != VK_SUCCESS) return false;
    VkMemoryRequirements req{};
    p_vkGetImageMemoryRequirements(d, g.image, &req);
    VkMemoryAllocateInfo ai{VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO};
    ai.allocationSize = req.size;
    ai.memoryTypeIndex = memory_type(req.memoryTypeBits, VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
    if (p_vkAllocateMemory(d, &ai, nullptr, &g.memory) != VK_SUCCESS) return false;
    if (p_vkBindImageMemory(d, g.image, g.memory, 0) != VK_SUCCESS) return false;
    g.format = f, g.width = w, g.height = h;
    return true;
}

void destroy_image(GpuImage& g) {
    VkDevice d = vk_device();
    if (g.view) p_vkDestroyImageView(d, g.view, nullptr);
    if (g.image) p_vkDestroyImage(d, g.image, nullptr);
    if (g.memory) p_vkFreeMemory(d, g.memory, nullptr);
    g = GpuImage{};
}

void destroy_images() {
    if (fg.out_storage) p_vkDestroyImageView(vk_device(), fg.out_storage, nullptr), fg.out_storage = VK_NULL_HANDLE;
    destroy_image(fg.out);
    destroy_image(fg.frame[0]);
    destroy_image(fg.frame[1]);
    fg.source_format = VK_FORMAT_UNDEFINED;
    fg.have_prev = false;
}

bool resize(const GpuImage& src) {
    if (fg.out.image && fg.out.width == src.width && fg.out.height == src.height && fg.source_format == src.format)
        return true;
    // Raw copies keep the bytes, so the engine sees and writes the values as stored (UNORM) whatever the frame's format
    // says, and the result is sampled back in the frame's own format. Sampling an sRGB frame as sRGB here would decode
    // it once more than it is encoded: every generated picture darker than the real ones, a flicker.
    VkFormat raw, shown = src.format;
    switch (src.format) {
        case VK_FORMAT_R8G8B8A8_SRGB:
        case VK_FORMAT_R8G8B8A8_UNORM: raw = VK_FORMAT_R8G8B8A8_UNORM; break;
        case VK_FORMAT_B8G8R8A8_SRGB:
        case VK_FORMAT_B8G8R8A8_UNORM:
            raw = VK_FORMAT_B8G8R8A8_UNORM;
            shown = src.format == VK_FORMAT_B8G8R8A8_SRGB ? VK_FORMAT_R8G8B8A8_SRGB : VK_FORMAT_R8G8B8A8_UNORM;
            break;
        default: return false;
    }
    p_vkDeviceWaitIdle(vk_device());
    destroy_images();
    present_forget_sets();  // a new view may reuse the handle of an old one
    for (GpuImage& g : fg.frame) {
        if (!make_image(g, raw, src.width, src.height, VK_IMAGE_USAGE_TRANSFER_DST_BIT | VK_IMAGE_USAGE_SAMPLED_BIT, 0))
            return false;
        g.view = make_view(g.image, raw, VK_IMAGE_USAGE_SAMPLED_BIT);
        if (!g.view) return false;
    }
    if (!make_image(fg.out, VK_FORMAT_R8G8B8A8_UNORM, src.width, src.height,
                    VK_IMAGE_USAGE_STORAGE_BIT | VK_IMAGE_USAGE_SAMPLED_BIT,
                    VK_IMAGE_CREATE_MUTABLE_FORMAT_BIT | VK_IMAGE_CREATE_EXTENDED_USAGE_BIT))
        return false;
    fg.out_storage = make_view(fg.out.image, VK_FORMAT_R8G8B8A8_UNORM, VK_IMAGE_USAGE_STORAGE_BIT);
    fg.out.view = make_view(fg.out.image, shown, VK_IMAGE_USAGE_SAMPLED_BIT);
    if (!fg.out_storage || !fg.out.view ||
        !fg.engine.onResize({src.width, src.height}, VK_FORMAT_R8G8B8A8_UNORM))
        return false;
    fg.source_format = src.format;
    log("framegen: %ux%u, quality %d", src.width, src.height, fg.quality);
    return true;
}

}  // namespace

// False: no frame generation for this frame. generate: there is a previous frame, and showing an extra one fits
// between two real ones on this display.
bool framegen_prepare(const GpuImage& src, uint64_t refresh_ns, bool* generate) {
    *generate = false;
    if (!framegen_enabled() || src.layout == VK_IMAGE_LAYOUT_UNDEFINED || src.levels != 1 || src.layers != 1 ||
        !start()) {
        fg.have_prev = false;
        return false;
    }
    if (const int q = quality_setting(); q != fg.quality) {
        p_vkDeviceWaitIdle(vk_device());
        fg.quality = q;
        fg.engine.configure(config_for(q));
    }
    if (!resize(src)) {
        destroy_images();
        fg.have_prev = false;
        return false;
    }
    const uint64_t now = plat::monotonic_ns();
    const uint64_t dt = fg.last_ns ? now - fg.last_ns : 0;
    fg.last_ns = now;
    if (dt > 250'000'000ull) fg.have_prev = false;  // a pause or a load: the old frame is unrelated
    else if (dt) fg.interval_ns = (fg.interval_ns * 7 + dt) / 8;
    // Only when the game is paced slower than the display: at the display's own rate there is no room for an extra
    // picture, and waiting for one would halve the game's speed.
    const uint64_t pace = present_pace_period_ns();
    *generate = fg.have_prev && pace * 10 >= refresh_ns * 16;
    return true;
}

// Keeps src as the current frame and, with generate, returns the picture between it and the one before.
GpuImage* framegen_record(VkCommandBuffer cb, GpuImage& src, bool generate) {
    GpuImage& cur = fg.frame[fg.cur];
    GpuImage& prev = fg.frame[fg.cur ^ 1];
    transition(cb, src, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL);
    cur.layout = VK_IMAGE_LAYOUT_UNDEFINED;  // overwritten whole
    transition(cb, cur, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL);
    VkImageCopy rg{};
    rg.srcSubresource = rg.dstSubresource = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1};
    rg.extent = {src.width, src.height, 1};
    p_vkCmdCopyImage(cb, src.image, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, cur.image,
                     VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, 1, &rg);
    transition(cb, cur, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL);
    GpuImage* made = nullptr;
    if (generate) {
        fg.out.layout = VK_IMAGE_LAYOUT_UNDEFINED;
        transition(cb, fg.out, VK_IMAGE_LAYOUT_GENERAL);
        fg.engine.record(cb, prev.view, cur.view, fg.out_storage, 0.5f, uint32_t(fg.cur));
        transition(cb, fg.out, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL);
        fg.out.is_window_target = true;
        fg.out.present_crop_x = src.present_crop_x, fg.out.present_crop_y = src.present_crop_y;
        fg.out.present_crop_w = src.present_crop_w, fg.out.present_crop_h = src.present_crop_h;
        made = &fg.out;
    }
    fg.cur ^= 1, fg.have_prev = true;
    return made;
}

// Half of the time between two real frames: when the real frame follows the generated one.
uint64_t framegen_half_interval_ns() {
    const uint64_t half = fg.interval_ns / 2;
    return half < 20'000'000ull ? half : 20'000'000ull;
}

// Switched off: the engine and its images are freed.
void framegen_release() {
    fg.failed = false;
    if (!fg.started) return;
    p_vkDeviceWaitIdle(vk_device());
    destroy_images();
    present_forget_sets();
    fg.engine.destroy();
    fg.started = false;
    fg.quality = -1;
    fg.last_ns = 0;
}

}  // namespace nx::nvn
