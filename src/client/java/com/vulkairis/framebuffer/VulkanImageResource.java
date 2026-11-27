package com.vulkairis.framebuffer;

import com.vulkairis.backend.vulkanmod.VulkanBackendAdapter;
import com.vulkairis.vulkan.VulkanSyncPrimitives;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.LongBuffer;

/**
 * Encapsulates a Vulkan image allocation, dimensions, format, and layout transitions.
 */
public class VulkanImageResource {
    private static final Logger LOGGER = LoggerFactory.getLogger("Vulkairis/ImageResource");

    private final int width;
    private final int height;
    private final int format;
    private long imageHandle = 0L;
    private long memoryHandle = 0L;
    private int currentLayout = VK10.VK_IMAGE_LAYOUT_UNDEFINED;

    public VulkanImageResource(int width, int height, int format, int usage) {
        this.width = width;
        this.height = height;
        this.format = format;

        VkDevice device = VulkanBackendAdapter.getDevice();
        if (!VulkanBackendAdapter.isLive(device)) return;

        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkImageCreateInfo imageInfo = VkImageCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO)
                    .imageType(VK10.VK_IMAGE_TYPE_2D)
                    .extent(e -> e.width(width).height(height).depth(1))
                    .mipLevels(1)
                    .arrayLayers(1)
                    .format(format)
                    .tiling(VK10.VK_IMAGE_TILING_OPTIMAL)
                    .initialLayout(VK10.VK_IMAGE_LAYOUT_UNDEFINED)
                    .usage(usage)
                    .sharingMode(VK10.VK_SHARING_MODE_EXCLUSIVE)
                    .samples(VK10.VK_SAMPLE_COUNT_1_BIT);

            LongBuffer pImage = stack.mallocLong(1);
            int res = VK10.vkCreateImage(device, imageInfo, null, pImage);
            if (res != VK10.VK_SUCCESS) {
                LOGGER.error("[Vulkairis/Image] vkCreateImage failed: {}", res);
                return;
            }
            this.imageHandle = pImage.get(0);

            // An image without bound memory is incomplete: recording layout barriers against it
            // faults inside the driver (observed in igvk64.dll). Query requirements, allocate
            // device-local memory and bind it so every handle we hand out is fully backed.
            VkMemoryRequirements requirements = VkMemoryRequirements.calloc(stack);
            VK10.vkGetImageMemoryRequirements(device, imageHandle, requirements);
            int memoryType = findMemoryType(requirements.memoryTypeBits());
            if (memoryType < 0) {
                LOGGER.error("[Vulkairis/Image] No device-local memory type for image 0x{}",
                        Long.toHexString(imageHandle));
                VK10.vkDestroyImage(device, imageHandle, null);
                imageHandle = 0L;
                return;
            }

            VkMemoryAllocateInfo allocateInfo = VkMemoryAllocateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO)
                    .allocationSize(requirements.size())
                    .memoryTypeIndex(memoryType);
            LongBuffer pMemory = stack.mallocLong(1);
            if (VK10.vkAllocateMemory(device, allocateInfo, null, pMemory) != VK10.VK_SUCCESS) {
                LOGGER.error("[Vulkairis/Image] vkAllocateMemory failed for image 0x{}",
                        Long.toHexString(imageHandle));
                VK10.vkDestroyImage(device, imageHandle, null);
                imageHandle = 0L;
                return;
            }
            this.memoryHandle = pMemory.get(0);
            if (VK10.vkBindImageMemory(device, imageHandle, memoryHandle, 0L) != VK10.VK_SUCCESS) {
                LOGGER.error("[Vulkairis/Image] vkBindImageMemory failed for image 0x{}",
                        Long.toHexString(imageHandle));
                VK10.vkDestroyImage(device, imageHandle, null);
                VK10.vkFreeMemory(device, memoryHandle, null);
                imageHandle = 0L;
                memoryHandle = 0L;
                return;
            }
            LOGGER.debug("[Vulkairis/Image] Allocated backed VkImage 0x{} ({}x{}, format: {})",
                    Long.toHexString(imageHandle), width, height, format);
        } catch (Throwable t) {
            LOGGER.error("[Vulkairis/Image] Error creating image: {}", t.getMessage());
            if (imageHandle != 0L) {
                VK10.vkDestroyImage(VulkanBackendAdapter.getDevice(), imageHandle, null);
                imageHandle = 0L;
            }
            if (memoryHandle != 0L) {
                VK10.vkFreeMemory(VulkanBackendAdapter.getDevice(), memoryHandle, null);
                memoryHandle = 0L;
            }
        }
    }

    /** @return a device-local memory type accepting {@code typeFilter}, or -1 when none exists */
    private static int findMemoryType(int typeFilter) {
        VkPhysicalDevice physical = VulkanBackendAdapter.getPhysicalDevice();
        if (physical == null) return -1;
        VkPhysicalDeviceMemoryProperties properties = VkPhysicalDeviceMemoryProperties.malloc();
        try {
            VK10.vkGetPhysicalDeviceMemoryProperties(physical, properties);
            for (int i = 0; i < properties.memoryTypeCount(); i++) {
                boolean compatible = (typeFilter & (1 << i)) != 0;
                boolean deviceLocal = (properties.memoryTypes(i).propertyFlags()
                        & VK10.VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT) != 0;
                if (compatible && deviceLocal) return i;
            }
            // Fall back to any compatible heap rather than leaving the image unbacked.
            for (int i = 0; i < properties.memoryTypeCount(); i++) {
                if ((typeFilter & (1 << i)) != 0) return i;
            }
            return -1;
        } finally {
            properties.free();
        }
    }

    public void transitionLayout(VkCommandBuffer cmd, int newLayout, int srcAccess, int dstAccess, int srcStage, int dstStage, int aspect) {
        if (cmd == null || imageHandle == 0L || currentLayout == newLayout) return;

        VulkanSyncPrimitives.pipelineImageBarrier(cmd, imageHandle, currentLayout, newLayout, srcAccess, dstAccess, srcStage, dstStage, aspect);
        this.currentLayout = newLayout;
    }

    public long getImageHandle() {
        return imageHandle;
    }

    public int getWidth() {
        return width;
    }

    public int getHeight() {
        return height;
    }

    public int getFormat() {
        return format;
    }

    public int getCurrentLayout() {
        return currentLayout;
    }

    public void destroy() {
        VkDevice device = VulkanBackendAdapter.getDevice();
        if (VulkanBackendAdapter.isLive(device)) {
            if (imageHandle != 0L) {
                VK10.vkDestroyImage(device, imageHandle, null);
                imageHandle = 0L;
            }
            if (memoryHandle != 0L) {
                VK10.vkFreeMemory(device, memoryHandle, null);
                memoryHandle = 0L;
            }
        }
    }
}
