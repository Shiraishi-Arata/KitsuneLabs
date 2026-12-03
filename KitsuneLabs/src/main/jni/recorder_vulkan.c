/*
 * Vulkan swapchain readback for the built-in recorder.
 *
 * This file deliberately resolves every Vulkan entry point through the
 * application's loader.  In particular, do not add -lvulkan: the launcher can
 * redirect the loader and its associated ICDs before the renderer starts.
 */

#include <android/log.h>
#include <limits.h>
#include <pthread.h>
#include <stdbool.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <vulkan/vulkan.h>

#include "recorder_bridge.h"

#define RECORDER_VK_LOG_TAG "KitsuneRecorderVK"
#define RECORDER_VK_LOGE(...) \
    __android_log_print(ANDROID_LOG_ERROR, RECORDER_VK_LOG_TAG, __VA_ARGS__)
#define RECORDER_VK_LOGW(...) \
    __android_log_print(ANDROID_LOG_WARN, RECORDER_VK_LOG_TAG, __VA_ARGS__)

typedef struct recorder_vk_instance {
    VkInstance handle;
    PFN_vkGetInstanceProcAddr get_instance_proc_addr;
    struct recorder_vk_instance *next;
} recorder_vk_instance_t;

typedef struct recorder_vk_physical {
    VkPhysicalDevice handle;
    VkInstance instance;
    struct recorder_vk_physical *next;
} recorder_vk_physical_t;

typedef struct recorder_vk_device {
    VkDevice handle;
    VkPhysicalDevice physical;
    VkInstance instance;
    PFN_vkGetDeviceProcAddr GetDeviceProcAddr;

    PFN_vkDestroyDevice DestroyDevice;
    PFN_vkGetDeviceQueue GetDeviceQueue;
    PFN_vkGetDeviceQueue2 GetDeviceQueue2;
    PFN_vkDeviceWaitIdle DeviceWaitIdle;
    PFN_vkCreateSwapchainKHR CreateSwapchainKHR;
    PFN_vkDestroySwapchainKHR DestroySwapchainKHR;
    PFN_vkQueuePresentKHR QueuePresentKHR;
    PFN_vkGetSwapchainImagesKHR GetSwapchainImagesKHR;

    PFN_vkCreateBuffer CreateBuffer;
    PFN_vkDestroyBuffer DestroyBuffer;
    PFN_vkGetBufferMemoryRequirements GetBufferMemoryRequirements;
    PFN_vkAllocateMemory AllocateMemory;
    PFN_vkFreeMemory FreeMemory;
    PFN_vkBindBufferMemory BindBufferMemory;
    PFN_vkMapMemory MapMemory;
    PFN_vkUnmapMemory UnmapMemory;
    PFN_vkInvalidateMappedMemoryRanges InvalidateMappedMemoryRanges;
    PFN_vkCreateCommandPool CreateCommandPool;
    PFN_vkDestroyCommandPool DestroyCommandPool;
    PFN_vkAllocateCommandBuffers AllocateCommandBuffers;
    PFN_vkBeginCommandBuffer BeginCommandBuffer;
    PFN_vkEndCommandBuffer EndCommandBuffer;
    PFN_vkCmdPipelineBarrier CmdPipelineBarrier;
    PFN_vkCmdCopyImageToBuffer CmdCopyImageToBuffer;
    PFN_vkQueueSubmit QueueSubmit;
    PFN_vkCreateFence CreateFence;
    PFN_vkDestroyFence DestroyFence;
    PFN_vkWaitForFences WaitForFences;
    PFN_vkResetFences ResetFences;
    PFN_vkGetPhysicalDeviceMemoryProperties GetPhysicalDeviceMemoryProperties;

    struct recorder_vk_device *next;
} recorder_vk_device_t;

typedef struct recorder_vk_queue {
    VkQueue handle;
    VkDevice device;
    uint32_t family;
    uint32_t index;
    struct recorder_vk_queue *next;
} recorder_vk_queue_t;

typedef struct recorder_vk_swapchain {
    VkSwapchainKHR handle;
    VkDevice device;
    VkFormat format;
    uint32_t width;
    uint32_t height;

    VkImage *images;
    uint32_t image_count;
    uint64_t present_layout_mask;
    VkBuffer buffer;
    VkDeviceMemory memory;
    VkDeviceSize buffer_size;
    bool memory_non_coherent;
    VkCommandPool command_pool;
    VkCommandBuffer command_buffer;
    VkFence fence;
    uint32_t queue_family;
    bool has_transfer_source_usage;
    bool resources_ready;
    bool setup_failed;
    bool failure_logged;
    bool runtime_failure_logged;

    struct recorder_vk_swapchain *next;
} recorder_vk_swapchain_t;

typedef struct {
    PFN_vkGetInstanceProcAddr GetInstanceProcAddr;
    PFN_vkGetDeviceProcAddr GetDeviceProcAddr;
    PFN_vkCreateInstance CreateInstance;
    PFN_vkDestroyInstance DestroyInstance;
    PFN_vkEnumeratePhysicalDevices EnumeratePhysicalDevices;
    PFN_vkCreateDevice CreateDevice;
    PFN_vkDestroyDevice DestroyDevice;
    PFN_vkGetDeviceQueue GetDeviceQueue;
    PFN_vkGetDeviceQueue2 GetDeviceQueue2;
    PFN_vkCreateSwapchainKHR CreateSwapchainKHR;
    PFN_vkDestroySwapchainKHR DestroySwapchainKHR;
    PFN_vkQueuePresentKHR QueuePresentKHR;
} recorder_vk_direct_t;

static pthread_mutex_t g_vk_lock = PTHREAD_MUTEX_INITIALIZER;
static recorder_vk_direct_t g_direct;
static recorder_vk_instance_t *g_instances;
static recorder_vk_physical_t *g_physical_devices;
static recorder_vk_device_t *g_devices;
static recorder_vk_queue_t *g_queues;
static recorder_vk_swapchain_t *g_swapchains;

static VkResult recorder_vk_CreateInstance(
    const VkInstanceCreateInfo *pCreateInfo,
    const VkAllocationCallbacks *pAllocator, VkInstance *pInstance);
static void recorder_vk_DestroyInstance(
    VkInstance instance, const VkAllocationCallbacks *pAllocator);
static VkResult recorder_vk_EnumeratePhysicalDevices(
    VkInstance instance, uint32_t *pPhysicalDeviceCount,
    VkPhysicalDevice *pPhysicalDevices);
static VkResult recorder_vk_CreateDevice(
    VkPhysicalDevice physicalDevice, const VkDeviceCreateInfo *pCreateInfo,
    const VkAllocationCallbacks *pAllocator, VkDevice *pDevice);
static void recorder_vk_DestroyDevice(
    VkDevice device, const VkAllocationCallbacks *pAllocator);
static void recorder_vk_GetDeviceQueue(
    VkDevice device, uint32_t queueFamilyIndex, uint32_t queueIndex,
    VkQueue *pQueue);
static void recorder_vk_GetDeviceQueue2(
    VkDevice device, const VkDeviceQueueInfo2 *pQueueInfo, VkQueue *pQueue);
static VkResult recorder_vk_CreateSwapchainKHR(
    VkDevice device, const VkSwapchainCreateInfoKHR *pCreateInfo,
    const VkAllocationCallbacks *pAllocator, VkSwapchainKHR *pSwapchain);
static void recorder_vk_DestroySwapchainKHR(
    VkDevice device, VkSwapchainKHR swapchain,
    const VkAllocationCallbacks *pAllocator);
static VkResult recorder_vk_QueuePresentKHR(
    VkQueue queue, const VkPresentInfoKHR *pPresentInfo);
static PFN_vkVoidFunction recorder_vk_GetInstanceProcAddr(
    VkInstance instance, const char *pName);
static PFN_vkVoidFunction recorder_vk_GetDeviceProcAddr(
    VkDevice device, const char *pName);

static recorder_vk_instance_t *find_instance(VkInstance handle) {
    recorder_vk_instance_t *result;
    pthread_mutex_lock(&g_vk_lock);
    for (result = g_instances; result != NULL; result = result->next) {
        if (result->handle == handle) break;
    }
    pthread_mutex_unlock(&g_vk_lock);
    return result;
}

static recorder_vk_device_t *find_device(VkDevice handle) {
    recorder_vk_device_t *result;
    pthread_mutex_lock(&g_vk_lock);
    for (result = g_devices; result != NULL; result = result->next) {
        if (result->handle == handle) break;
    }
    pthread_mutex_unlock(&g_vk_lock);
    return result;
}

static recorder_vk_queue_t *find_queue(VkQueue handle) {
    recorder_vk_queue_t *result;
    pthread_mutex_lock(&g_vk_lock);
    for (result = g_queues; result != NULL; result = result->next) {
        if (result->handle == handle) break;
    }
    pthread_mutex_unlock(&g_vk_lock);
    return result;
}

static recorder_vk_swapchain_t *find_swapchain(VkSwapchainKHR handle) {
    recorder_vk_swapchain_t *result;
    pthread_mutex_lock(&g_vk_lock);
    for (result = g_swapchains; result != NULL; result = result->next) {
        if (result->handle == handle) break;
    }
    pthread_mutex_unlock(&g_vk_lock);
    return result;
}

static VkInstance instance_for_physical(VkPhysicalDevice physical) {
    VkInstance instance = VK_NULL_HANDLE;
    pthread_mutex_lock(&g_vk_lock);
    for (recorder_vk_physical_t *it = g_physical_devices; it != NULL; it = it->next) {
        if (it->handle == physical) {
            instance = it->instance;
            break;
        }
    }
    pthread_mutex_unlock(&g_vk_lock);
    return instance;
}

static PFN_vkVoidFunction real_instance_proc(VkInstance instance, const char *name) {
    recorder_vk_instance_t *record = instance != VK_NULL_HANDLE
        ? find_instance(instance) : NULL;
    PFN_vkGetInstanceProcAddr get_proc = record != NULL
        ? record->get_instance_proc_addr : g_direct.GetInstanceProcAddr;
    return get_proc != NULL ? get_proc(instance, name) : NULL;
}

static void remember_instance(VkInstance instance) {
    if (instance == VK_NULL_HANDLE || g_direct.GetInstanceProcAddr == NULL ||
        find_instance(instance) != NULL) {
        return;
    }
    recorder_vk_instance_t *record = calloc(1, sizeof(*record));
    if (record == NULL) return;
    record->handle = instance;
    record->get_instance_proc_addr = g_direct.GetInstanceProcAddr;
    pthread_mutex_lock(&g_vk_lock);
    record->next = g_instances;
    g_instances = record;
    pthread_mutex_unlock(&g_vk_lock);
}

static void remember_physical(VkPhysicalDevice physical, VkInstance instance) {
    if (physical == VK_NULL_HANDLE) return;
    pthread_mutex_lock(&g_vk_lock);
    for (recorder_vk_physical_t *it = g_physical_devices; it != NULL; it = it->next) {
        if (it->handle == physical) {
            it->instance = instance;
            pthread_mutex_unlock(&g_vk_lock);
            return;
        }
    }
    pthread_mutex_unlock(&g_vk_lock);

    recorder_vk_physical_t *record = calloc(1, sizeof(*record));
    if (record == NULL) return;
    record->handle = physical;
    record->instance = instance;
    pthread_mutex_lock(&g_vk_lock);
    record->next = g_physical_devices;
    g_physical_devices = record;
    pthread_mutex_unlock(&g_vk_lock);
}

static void remember_queue(VkQueue queue, VkDevice device,
                           uint32_t family, uint32_t index) {
    if (queue == VK_NULL_HANDLE) return;
    pthread_mutex_lock(&g_vk_lock);
    for (recorder_vk_queue_t *it = g_queues; it != NULL; it = it->next) {
        if (it->handle == queue) {
            it->device = device;
            it->family = family;
            it->index = index;
            pthread_mutex_unlock(&g_vk_lock);
            return;
        }
    }
    pthread_mutex_unlock(&g_vk_lock);

    recorder_vk_queue_t *record = calloc(1, sizeof(*record));
    if (record == NULL) return;
    record->handle = queue;
    record->device = device;
    record->family = family;
    record->index = index;
    pthread_mutex_lock(&g_vk_lock);
    record->next = g_queues;
    g_queues = record;
    pthread_mutex_unlock(&g_vk_lock);
}

static void *hooked_pointer(const char *name) {
    if (strcmp(name, "vkGetInstanceProcAddr") == 0)
        return (void *)recorder_vk_GetInstanceProcAddr;
    if (strcmp(name, "vkGetDeviceProcAddr") == 0)
        return (void *)recorder_vk_GetDeviceProcAddr;
    if (strcmp(name, "vkCreateInstance") == 0)
        return (void *)recorder_vk_CreateInstance;
    if (strcmp(name, "vkDestroyInstance") == 0)
        return (void *)recorder_vk_DestroyInstance;
    if (strcmp(name, "vkEnumeratePhysicalDevices") == 0)
        return (void *)recorder_vk_EnumeratePhysicalDevices;
    if (strcmp(name, "vkCreateDevice") == 0)
        return (void *)recorder_vk_CreateDevice;
    if (strcmp(name, "vkDestroyDevice") == 0)
        return (void *)recorder_vk_DestroyDevice;
    if (strcmp(name, "vkGetDeviceQueue") == 0)
        return (void *)recorder_vk_GetDeviceQueue;
    if (strcmp(name, "vkGetDeviceQueue2") == 0)
        return (void *)recorder_vk_GetDeviceQueue2;
    if (strcmp(name, "vkCreateSwapchainKHR") == 0)
        return (void *)recorder_vk_CreateSwapchainKHR;
    if (strcmp(name, "vkDestroySwapchainKHR") == 0)
        return (void *)recorder_vk_DestroySwapchainKHR;
    if (strcmp(name, "vkQueuePresentKHR") == 0)
        return (void *)recorder_vk_QueuePresentKHR;
    return NULL;
}

static PFN_vkVoidFunction hook_resolved(const char *name, PFN_vkVoidFunction resolved) {
    if (name == NULL || resolved == NULL) return resolved;
    void *hook = hooked_pointer(name);
    return hook != NULL ? (PFN_vkVoidFunction)hook : resolved;
}

void *recorder_vk_interpose(const char *name, void *resolved) {
    if (name == NULL || resolved == NULL) return resolved;
    void *hook = hooked_pointer(name);
    if (hook == NULL || resolved == hook) return resolved;

    pthread_mutex_lock(&g_vk_lock);
#define SAVE_DIRECT(vk_name, field)                                                \
    if (strcmp(name, #vk_name) == 0 && g_direct.field == NULL)                     \
        g_direct.field = (PFN_##vk_name)resolved
    SAVE_DIRECT(vkGetInstanceProcAddr, GetInstanceProcAddr);
    SAVE_DIRECT(vkGetDeviceProcAddr, GetDeviceProcAddr);
    SAVE_DIRECT(vkCreateInstance, CreateInstance);
    SAVE_DIRECT(vkDestroyInstance, DestroyInstance);
    SAVE_DIRECT(vkEnumeratePhysicalDevices, EnumeratePhysicalDevices);
    SAVE_DIRECT(vkCreateDevice, CreateDevice);
    SAVE_DIRECT(vkDestroyDevice, DestroyDevice);
    SAVE_DIRECT(vkGetDeviceQueue, GetDeviceQueue);
    SAVE_DIRECT(vkGetDeviceQueue2, GetDeviceQueue2);
    SAVE_DIRECT(vkCreateSwapchainKHR, CreateSwapchainKHR);
    SAVE_DIRECT(vkDestroySwapchainKHR, DestroySwapchainKHR);
    SAVE_DIRECT(vkQueuePresentKHR, QueuePresentKHR);
#undef SAVE_DIRECT
    pthread_mutex_unlock(&g_vk_lock);
    return hook;
}

static PFN_vkVoidFunction recorder_vk_GetInstanceProcAddr(
    VkInstance instance, const char *pName) {
    if (instance != VK_NULL_HANDLE) remember_instance(instance);
    return hook_resolved(pName, real_instance_proc(instance, pName));
}

static PFN_vkVoidFunction recorder_vk_GetDeviceProcAddr(
    VkDevice device, const char *pName) {
    recorder_vk_device_t *record = find_device(device);
    PFN_vkGetDeviceProcAddr get_proc = record != NULL
        ? record->GetDeviceProcAddr : g_direct.GetDeviceProcAddr;
    PFN_vkVoidFunction resolved = get_proc != NULL ? get_proc(device, pName) : NULL;
    return hook_resolved(pName, resolved);
}

static VkResult recorder_vk_CreateInstance(
    const VkInstanceCreateInfo *pCreateInfo,
    const VkAllocationCallbacks *pAllocator, VkInstance *pInstance) {
    PFN_vkCreateInstance real = g_direct.CreateInstance;
    if (real == NULL) {
        real = (PFN_vkCreateInstance)real_instance_proc(VK_NULL_HANDLE, "vkCreateInstance");
    }
    if (real == NULL) return VK_ERROR_INITIALIZATION_FAILED;
    VkResult result = real(pCreateInfo, pAllocator, pInstance);
    if (result == VK_SUCCESS && pInstance != NULL) remember_instance(*pInstance);
    return result;
}

static VkResult recorder_vk_EnumeratePhysicalDevices(
    VkInstance instance, uint32_t *pPhysicalDeviceCount,
    VkPhysicalDevice *pPhysicalDevices) {
    remember_instance(instance);
    PFN_vkEnumeratePhysicalDevices real = (PFN_vkEnumeratePhysicalDevices)
        real_instance_proc(instance, "vkEnumeratePhysicalDevices");
    if (real == NULL) real = g_direct.EnumeratePhysicalDevices;
    if (real == NULL) return VK_ERROR_INITIALIZATION_FAILED;

    VkResult result = real(instance, pPhysicalDeviceCount, pPhysicalDevices);
    if ((result == VK_SUCCESS || result == VK_INCOMPLETE) &&
        pPhysicalDevices != NULL && pPhysicalDeviceCount != NULL) {
        for (uint32_t i = 0; i < *pPhysicalDeviceCount; ++i)
            remember_physical(pPhysicalDevices[i], instance);
    }
    return result;
}

static void load_device_dispatch(recorder_vk_device_t *record) {
    PFN_vkGetDeviceProcAddr get = record->GetDeviceProcAddr;
    if (get == NULL) return;
    VkDevice device = record->handle;
#define LOAD_DEVICE(member, name) record->member = (PFN_##name)get(device, #name)
    LOAD_DEVICE(DestroyDevice, vkDestroyDevice);
    LOAD_DEVICE(GetDeviceQueue, vkGetDeviceQueue);
    LOAD_DEVICE(GetDeviceQueue2, vkGetDeviceQueue2);
    LOAD_DEVICE(DeviceWaitIdle, vkDeviceWaitIdle);
    LOAD_DEVICE(CreateSwapchainKHR, vkCreateSwapchainKHR);
    LOAD_DEVICE(DestroySwapchainKHR, vkDestroySwapchainKHR);
    LOAD_DEVICE(QueuePresentKHR, vkQueuePresentKHR);
    LOAD_DEVICE(GetSwapchainImagesKHR, vkGetSwapchainImagesKHR);
    LOAD_DEVICE(CreateBuffer, vkCreateBuffer);
    LOAD_DEVICE(DestroyBuffer, vkDestroyBuffer);
    LOAD_DEVICE(GetBufferMemoryRequirements, vkGetBufferMemoryRequirements);
    LOAD_DEVICE(AllocateMemory, vkAllocateMemory);
    LOAD_DEVICE(FreeMemory, vkFreeMemory);
    LOAD_DEVICE(BindBufferMemory, vkBindBufferMemory);
    LOAD_DEVICE(MapMemory, vkMapMemory);
    LOAD_DEVICE(UnmapMemory, vkUnmapMemory);
    LOAD_DEVICE(InvalidateMappedMemoryRanges, vkInvalidateMappedMemoryRanges);
    LOAD_DEVICE(CreateCommandPool, vkCreateCommandPool);
    LOAD_DEVICE(DestroyCommandPool, vkDestroyCommandPool);
    LOAD_DEVICE(AllocateCommandBuffers, vkAllocateCommandBuffers);
    LOAD_DEVICE(BeginCommandBuffer, vkBeginCommandBuffer);
    LOAD_DEVICE(EndCommandBuffer, vkEndCommandBuffer);
    LOAD_DEVICE(CmdPipelineBarrier, vkCmdPipelineBarrier);
    LOAD_DEVICE(CmdCopyImageToBuffer, vkCmdCopyImageToBuffer);
    LOAD_DEVICE(QueueSubmit, vkQueueSubmit);
    LOAD_DEVICE(CreateFence, vkCreateFence);
    LOAD_DEVICE(DestroyFence, vkDestroyFence);
    LOAD_DEVICE(WaitForFences, vkWaitForFences);
    LOAD_DEVICE(ResetFences, vkResetFences);
#undef LOAD_DEVICE
    record->GetPhysicalDeviceMemoryProperties =
        (PFN_vkGetPhysicalDeviceMemoryProperties)real_instance_proc(
            record->instance, "vkGetPhysicalDeviceMemoryProperties");
}

static void remember_device(VkDevice device, VkPhysicalDevice physical,
                            VkInstance instance) {
    recorder_vk_device_t *record = calloc(1, sizeof(*record));
    if (record == NULL) {
        RECORDER_VK_LOGE("Unable to allocate device dispatch; Vulkan capture disabled");
        return;
    }
    record->handle = device;
    record->physical = physical;
    record->instance = instance;
    record->GetDeviceProcAddr = (PFN_vkGetDeviceProcAddr)
        real_instance_proc(instance, "vkGetDeviceProcAddr");
    if (record->GetDeviceProcAddr == NULL)
        record->GetDeviceProcAddr = g_direct.GetDeviceProcAddr;
    load_device_dispatch(record);

    pthread_mutex_lock(&g_vk_lock);
    record->next = g_devices;
    g_devices = record;
    pthread_mutex_unlock(&g_vk_lock);
}

static VkResult recorder_vk_CreateDevice(
    VkPhysicalDevice physicalDevice, const VkDeviceCreateInfo *pCreateInfo,
    const VkAllocationCallbacks *pAllocator, VkDevice *pDevice) {
    VkInstance instance = instance_for_physical(physicalDevice);
    PFN_vkCreateDevice real = (PFN_vkCreateDevice)
        real_instance_proc(instance, "vkCreateDevice");
    if (real == NULL) real = g_direct.CreateDevice;
    if (real == NULL) return VK_ERROR_INITIALIZATION_FAILED;

    VkResult result = real(physicalDevice, pCreateInfo, pAllocator, pDevice);
    if (result == VK_SUCCESS && pDevice != NULL)
        remember_device(*pDevice, physicalDevice, instance);
    return result;
}

static void release_capture_gpu(recorder_vk_swapchain_t *swapchain,
                                recorder_vk_device_t *device) {
    if (device != NULL) {
        if (swapchain->fence != VK_NULL_HANDLE && device->DestroyFence != NULL)
            device->DestroyFence(device->handle, swapchain->fence, NULL);
        if (swapchain->command_pool != VK_NULL_HANDLE && device->DestroyCommandPool != NULL)
            device->DestroyCommandPool(device->handle, swapchain->command_pool, NULL);
        if (swapchain->buffer != VK_NULL_HANDLE && device->DestroyBuffer != NULL)
            device->DestroyBuffer(device->handle, swapchain->buffer, NULL);
        if (swapchain->memory != VK_NULL_HANDLE && device->FreeMemory != NULL)
            device->FreeMemory(device->handle, swapchain->memory, NULL);
    }
    swapchain->fence = VK_NULL_HANDLE;
    swapchain->command_pool = VK_NULL_HANDLE;
    swapchain->command_buffer = VK_NULL_HANDLE;
    swapchain->buffer = VK_NULL_HANDLE;
    swapchain->memory = VK_NULL_HANDLE;
    swapchain->buffer_size = 0;
    swapchain->resources_ready = false;
}

static void release_capture_all(recorder_vk_swapchain_t *swapchain,
                                recorder_vk_device_t *device) {
    release_capture_gpu(swapchain, device);
    free(swapchain->images);
    swapchain->images = NULL;
    swapchain->image_count = 0;
}

static recorder_vk_swapchain_t *take_swapchain(VkSwapchainKHR handle) {
    recorder_vk_swapchain_t **link;
    recorder_vk_swapchain_t *result = NULL;
    pthread_mutex_lock(&g_vk_lock);
    for (link = &g_swapchains; *link != NULL; link = &(*link)->next) {
        if ((*link)->handle == handle) {
            result = *link;
            *link = result->next;
            result->next = NULL;
            break;
        }
    }
    pthread_mutex_unlock(&g_vk_lock);
    return result;
}

static recorder_vk_swapchain_t *take_device_swapchain(VkDevice device) {
    recorder_vk_swapchain_t **link;
    recorder_vk_swapchain_t *result = NULL;
    pthread_mutex_lock(&g_vk_lock);
    for (link = &g_swapchains; *link != NULL; link = &(*link)->next) {
        if ((*link)->device == device) {
            result = *link;
            *link = result->next;
            result->next = NULL;
            break;
        }
    }
    pthread_mutex_unlock(&g_vk_lock);
    return result;
}

static void remove_queues_for_device(VkDevice device) {
    pthread_mutex_lock(&g_vk_lock);
    recorder_vk_queue_t **link = &g_queues;
    while (*link != NULL) {
        recorder_vk_queue_t *queue = *link;
        if (queue->device == device) {
            *link = queue->next;
            free(queue);
        } else {
            link = &queue->next;
        }
    }
    pthread_mutex_unlock(&g_vk_lock);
}

static recorder_vk_device_t *take_device(VkDevice device) {
    recorder_vk_device_t **link;
    recorder_vk_device_t *result = NULL;
    pthread_mutex_lock(&g_vk_lock);
    for (link = &g_devices; *link != NULL; link = &(*link)->next) {
        if ((*link)->handle == device) {
            result = *link;
            *link = result->next;
            result->next = NULL;
            break;
        }
    }
    pthread_mutex_unlock(&g_vk_lock);
    return result;
}

static void recorder_vk_DestroyDevice(
    VkDevice device, const VkAllocationCallbacks *pAllocator) {
    recorder_vk_device_t *record = take_device(device);
    PFN_vkDestroyDevice real = record != NULL && record->DestroyDevice != NULL
        ? record->DestroyDevice : g_direct.DestroyDevice;

    if (record != NULL) {
        if (record->DeviceWaitIdle != NULL) record->DeviceWaitIdle(device);
        recorder_vk_swapchain_t *swapchain;
        while ((swapchain = take_device_swapchain(device)) != NULL) {
            release_capture_all(swapchain, record);
            free(swapchain);
        }
    }
    if (real != NULL) real(device, pAllocator);
    remove_queues_for_device(device);
    free(record);
}

static void recorder_vk_GetDeviceQueue(
    VkDevice device, uint32_t queueFamilyIndex, uint32_t queueIndex,
    VkQueue *pQueue) {
    recorder_vk_device_t *record = find_device(device);
    PFN_vkGetDeviceQueue real = record != NULL && record->GetDeviceQueue != NULL
        ? record->GetDeviceQueue : g_direct.GetDeviceQueue;
    if (real == NULL) return;
    real(device, queueFamilyIndex, queueIndex, pQueue);
    if (pQueue != NULL) remember_queue(*pQueue, device, queueFamilyIndex, queueIndex);
}

static void recorder_vk_GetDeviceQueue2(
    VkDevice device, const VkDeviceQueueInfo2 *pQueueInfo, VkQueue *pQueue) {
    recorder_vk_device_t *record = find_device(device);
    PFN_vkGetDeviceQueue2 real = record != NULL && record->GetDeviceQueue2 != NULL
        ? record->GetDeviceQueue2 : g_direct.GetDeviceQueue2;
    if (real == NULL) return;
    real(device, pQueueInfo, pQueue);
    if (pQueue != NULL && pQueueInfo != NULL) {
        remember_queue(*pQueue, device, pQueueInfo->queueFamilyIndex,
                       pQueueInfo->queueIndex);
    }
}

static VkResult recorder_vk_CreateSwapchainKHR(
    VkDevice device, const VkSwapchainCreateInfoKHR *pCreateInfo,
    const VkAllocationCallbacks *pAllocator, VkSwapchainKHR *pSwapchain) {
    recorder_vk_device_t *record = find_device(device);
    PFN_vkCreateSwapchainKHR real = record != NULL && record->CreateSwapchainKHR != NULL
        ? record->CreateSwapchainKHR : g_direct.CreateSwapchainKHR;
    if (real == NULL) return VK_ERROR_INITIALIZATION_FAILED;
    if (pCreateInfo == NULL || pSwapchain == NULL)
        return real(device, pCreateInfo, pAllocator, pSwapchain);

    VkSwapchainCreateInfoKHR modified = *pCreateInfo;
    modified.imageUsage |= VK_IMAGE_USAGE_TRANSFER_SRC_BIT;
    VkResult result = real(device, &modified, pAllocator, pSwapchain);
    bool has_transfer_source_usage = result == VK_SUCCESS;
    if (result != VK_SUCCESS) {
        RECORDER_VK_LOGW("Swapchain transfer-source usage rejected (%d); retrying original",
                         (int)result);
        result = real(device, pCreateInfo, pAllocator, pSwapchain);
        has_transfer_source_usage = result == VK_SUCCESS &&
            (pCreateInfo->imageUsage & VK_IMAGE_USAGE_TRANSFER_SRC_BIT) != 0;
    }
    if (result != VK_SUCCESS) return result;

    recorder_vk_swapchain_t *swapchain = calloc(1, sizeof(*swapchain));
    if (swapchain == NULL) {
        RECORDER_VK_LOGE("Unable to allocate swapchain record; capture disabled");
        return result;
    }
    swapchain->handle = *pSwapchain;
    swapchain->device = device;
    swapchain->format = pCreateInfo->imageFormat;
    swapchain->width = pCreateInfo->imageExtent.width;
    swapchain->height = pCreateInfo->imageExtent.height;
    swapchain->has_transfer_source_usage = has_transfer_source_usage;
    pthread_mutex_lock(&g_vk_lock);
    swapchain->next = g_swapchains;
    g_swapchains = swapchain;
    pthread_mutex_unlock(&g_vk_lock);
    return result;
}

static void recorder_vk_DestroySwapchainKHR(
    VkDevice device, VkSwapchainKHR swapchain,
    const VkAllocationCallbacks *pAllocator) {
    recorder_vk_device_t *record = find_device(device);
    recorder_vk_swapchain_t *capture = take_swapchain(swapchain);
    if (capture != NULL) {
        if (record != NULL && record->DeviceWaitIdle != NULL)
            record->DeviceWaitIdle(device);
        release_capture_all(capture, record);
        free(capture);
    }
    PFN_vkDestroySwapchainKHR real = record != NULL && record->DestroySwapchainKHR != NULL
        ? record->DestroySwapchainKHR : g_direct.DestroySwapchainKHR;
    if (real != NULL) real(device, swapchain, pAllocator);
}

static void remove_instance_records(VkInstance instance) {
    pthread_mutex_lock(&g_vk_lock);
    recorder_vk_instance_t **instance_link = &g_instances;
    while (*instance_link != NULL) {
        recorder_vk_instance_t *it = *instance_link;
        if (it->handle == instance) {
            *instance_link = it->next;
            free(it);
        } else {
            instance_link = &it->next;
        }
    }
    recorder_vk_physical_t **physical_link = &g_physical_devices;
    while (*physical_link != NULL) {
        recorder_vk_physical_t *it = *physical_link;
        if (it->instance == instance) {
            *physical_link = it->next;
            free(it);
        } else {
            physical_link = &it->next;
        }
    }
    pthread_mutex_unlock(&g_vk_lock);
}

static void recorder_vk_DestroyInstance(
    VkInstance instance, const VkAllocationCallbacks *pAllocator) {
    PFN_vkDestroyInstance real = (PFN_vkDestroyInstance)
        real_instance_proc(instance, "vkDestroyInstance");
    if (real == NULL) real = g_direct.DestroyInstance;
    if (real != NULL) real(instance, pAllocator);
    remove_instance_records(instance);
}

static void capture_setup_failure(recorder_vk_swapchain_t *swapchain,
                                  const char *stage, VkResult result) {
    swapchain->setup_failed = true;
    if (!swapchain->failure_logged) {
        RECORDER_VK_LOGE("Capture setup failed at %s (%d)", stage, (int)result);
        swapchain->failure_logged = true;
    }
}

static void capture_runtime_failure(recorder_vk_swapchain_t *swapchain,
                                    const char *stage, VkResult result) {
    if (!swapchain->runtime_failure_logged) {
        RECORDER_VK_LOGE("Capture failed at %s (%d); further failures will not be logged",
                         stage, (int)result);
        swapchain->runtime_failure_logged = true;
    }
}

static bool capture_format_supported(VkFormat format, bool *swap_red_blue) {
    switch (format) {
        case VK_FORMAT_R8G8B8A8_UNORM:
        case VK_FORMAT_R8G8B8A8_SRGB:
            *swap_red_blue = false;
            return true;
        case VK_FORMAT_B8G8R8A8_UNORM:
        case VK_FORMAT_B8G8R8A8_SRGB:
            *swap_red_blue = true;
            return true;
        default:
            return false;
    }
}

static bool capture_functions_ready(const recorder_vk_device_t *d) {
    return d->DeviceWaitIdle != NULL &&
           d->GetSwapchainImagesKHR != NULL &&
           d->CreateBuffer != NULL && d->DestroyBuffer != NULL &&
           d->GetBufferMemoryRequirements != NULL &&
           d->AllocateMemory != NULL && d->FreeMemory != NULL &&
           d->BindBufferMemory != NULL && d->MapMemory != NULL &&
           d->UnmapMemory != NULL && d->InvalidateMappedMemoryRanges != NULL &&
           d->CreateCommandPool != NULL && d->DestroyCommandPool != NULL &&
           d->AllocateCommandBuffers != NULL && d->BeginCommandBuffer != NULL &&
           d->EndCommandBuffer != NULL && d->CmdPipelineBarrier != NULL &&
           d->CmdCopyImageToBuffer != NULL && d->QueueSubmit != NULL &&
           d->CreateFence != NULL && d->DestroyFence != NULL &&
           d->WaitForFences != NULL && d->ResetFences != NULL &&
           d->GetPhysicalDeviceMemoryProperties != NULL;
}

static uint32_t choose_memory_type(const VkPhysicalDeviceMemoryProperties *properties,
                                   uint32_t allowed_bits, bool *non_coherent) {
    uint32_t fallback = UINT32_MAX;
    for (uint32_t i = 0; i < properties->memoryTypeCount; ++i) {
        if ((allowed_bits & (1u << i)) == 0) continue;
        VkMemoryPropertyFlags flags = properties->memoryTypes[i].propertyFlags;
        if ((flags & VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT) == 0) continue;
        if ((flags & VK_MEMORY_PROPERTY_HOST_COHERENT_BIT) != 0) {
            *non_coherent = false;
            return i;
        }
        if (fallback == UINT32_MAX) fallback = i;
    }
    if (fallback != UINT32_MAX) *non_coherent = true;
    return fallback;
}

static bool initialize_capture(recorder_vk_swapchain_t *s,
                               recorder_vk_device_t *d, uint32_t queue_family) {
    if (s->resources_ready && s->queue_family == queue_family) return true;
    if (s->setup_failed) return false;
    if (!s->has_transfer_source_usage) {
        capture_setup_failure(s, "transfer-source usage", VK_ERROR_FORMAT_NOT_SUPPORTED);
        return false;
    }

    bool swap_red_blue;
    if (!capture_format_supported(s->format, &swap_red_blue)) {
        if (!s->failure_logged) {
            RECORDER_VK_LOGE("Unsupported swapchain format %u; capture disabled",
                             (unsigned int)s->format);
            s->failure_logged = true;
        }
        s->setup_failed = true;
        return false;
    }
    if (s->width < 2 || s->height < 2 || s->width > INT_MAX / 4 ||
        s->height > INT_MAX || !capture_functions_ready(d) ||
        d->physical == VK_NULL_HANDLE) {
        capture_setup_failure(s, "dispatch or dimensions", VK_ERROR_INITIALIZATION_FAILED);
        return false;
    }
    uint64_t byte_count = (uint64_t)s->width * (uint64_t)s->height * 4u;
    if (byte_count == 0 || byte_count > UINT64_MAX / 2u) {
        capture_setup_failure(s, "buffer size", VK_ERROR_OUT_OF_HOST_MEMORY);
        return false;
    }

    if (s->resources_ready || s->command_pool != VK_NULL_HANDLE)
        release_capture_gpu(s, d);
    s->queue_family = queue_family;

    VkResult result;
    if (s->images == NULL) {
        result = d->GetSwapchainImagesKHR(d->handle, s->handle, &s->image_count, NULL);
        if (result != VK_SUCCESS || s->image_count == 0) {
            capture_setup_failure(s, "vkGetSwapchainImagesKHR(count)", result);
            return false;
        }
        s->images = calloc(s->image_count, sizeof(*s->images));
        if (s->images == NULL) {
            capture_setup_failure(s, "image allocation", VK_ERROR_OUT_OF_HOST_MEMORY);
            return false;
        }
        result = d->GetSwapchainImagesKHR(d->handle, s->handle,
                                          &s->image_count, s->images);
        if (result != VK_SUCCESS || s->image_count == 0) {
            capture_setup_failure(s, "vkGetSwapchainImagesKHR", result);
            return false;
        }
    }

    s->buffer_size = (VkDeviceSize)byte_count;
    VkBufferCreateInfo buffer_info = {
        .sType = VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO,
        .size = s->buffer_size,
        .usage = VK_BUFFER_USAGE_TRANSFER_DST_BIT,
        .sharingMode = VK_SHARING_MODE_EXCLUSIVE,
    };
    result = d->CreateBuffer(d->handle, &buffer_info, NULL, &s->buffer);
    if (result != VK_SUCCESS) {
        capture_setup_failure(s, "vkCreateBuffer", result);
        return false;
    }

    VkMemoryRequirements requirements;
    d->GetBufferMemoryRequirements(d->handle, s->buffer, &requirements);
    VkPhysicalDeviceMemoryProperties memory_properties;
    d->GetPhysicalDeviceMemoryProperties(d->physical, &memory_properties);
    uint32_t memory_type = choose_memory_type(&memory_properties,
                                               requirements.memoryTypeBits,
                                               &s->memory_non_coherent);
    if (memory_type == UINT32_MAX) {
        capture_setup_failure(s, "host-visible memory selection", VK_ERROR_INITIALIZATION_FAILED);
        release_capture_gpu(s, d);
        return false;
    }
    VkMemoryAllocateInfo allocate_info = {
        .sType = VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO,
        .allocationSize = requirements.size,
        .memoryTypeIndex = memory_type,
    };
    result = d->AllocateMemory(d->handle, &allocate_info, NULL, &s->memory);
    if (result == VK_SUCCESS)
        result = d->BindBufferMemory(d->handle, s->buffer, s->memory, 0);
    if (result != VK_SUCCESS) {
        capture_setup_failure(s, "buffer memory allocation/binding", result);
        release_capture_gpu(s, d);
        return false;
    }

    VkCommandPoolCreateInfo pool_info = {
        .sType = VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO,
        .flags = VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT,
        .queueFamilyIndex = queue_family,
    };
    result = d->CreateCommandPool(d->handle, &pool_info, NULL, &s->command_pool);
    if (result == VK_SUCCESS) {
        VkCommandBufferAllocateInfo command_info = {
            .sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO,
            .commandPool = s->command_pool,
            .level = VK_COMMAND_BUFFER_LEVEL_PRIMARY,
            .commandBufferCount = 1,
        };
        result = d->AllocateCommandBuffers(d->handle, &command_info, &s->command_buffer);
    }
    if (result == VK_SUCCESS) {
        VkFenceCreateInfo fence_info = {
            .sType = VK_STRUCTURE_TYPE_FENCE_CREATE_INFO,
        };
        result = d->CreateFence(d->handle, &fence_info, NULL, &s->fence);
    }
    if (result != VK_SUCCESS) {
        capture_setup_failure(s, "command/fence creation", result);
        release_capture_gpu(s, d);
        return false;
    }

    s->resources_ready = true;
    return true;
}

static void capture_image(recorder_vk_swapchain_t *s, recorder_vk_device_t *d,
                          recorder_vk_queue_t *queue_record, VkQueue queue,
                          uint32_t image_index, int64_t timestamp_ns) {
    if (!initialize_capture(s, d, queue_record->family)) return;
    if (image_index >= s->image_count || image_index >= 64) {
        capture_runtime_failure(s, "image index", VK_ERROR_VALIDATION_FAILED_EXT);
        return;
    }
    bool was_presented = (s->present_layout_mask & (1ULL << image_index)) != 0;

    VkCommandBufferBeginInfo begin_info = {
        .sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO,
        .flags = VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT,
    };
    VkResult result = d->BeginCommandBuffer(s->command_buffer, &begin_info);
    if (result != VK_SUCCESS) {
        capture_runtime_failure(s, "vkBeginCommandBuffer", result);
        return;
    }

    VkImageMemoryBarrier barrier = {
        .sType = VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER,
        .srcAccessMask = was_presented ? VK_ACCESS_MEMORY_READ_BIT : 0,
        .dstAccessMask = VK_ACCESS_TRANSFER_READ_BIT,
        .oldLayout = was_presented
            ? VK_IMAGE_LAYOUT_PRESENT_SRC_KHR : VK_IMAGE_LAYOUT_UNDEFINED,
        .newLayout = VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
        .srcQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED,
        .dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED,
        .image = s->images[image_index],
        .subresourceRange = {
            .aspectMask = VK_IMAGE_ASPECT_COLOR_BIT,
            .baseMipLevel = 0,
            .levelCount = 1,
            .baseArrayLayer = 0,
            .layerCount = 1,
        },
    };
    d->CmdPipelineBarrier(s->command_buffer,
                          VK_PIPELINE_STAGE_ALL_COMMANDS_BIT,
                          VK_PIPELINE_STAGE_TRANSFER_BIT, 0,
                          0, NULL, 0, NULL, 1, &barrier);

    VkBufferImageCopy copy = {
        .bufferOffset = 0,
        .bufferRowLength = 0,
        .bufferImageHeight = 0,
        .imageSubresource = {
            .aspectMask = VK_IMAGE_ASPECT_COLOR_BIT,
            .mipLevel = 0,
            .baseArrayLayer = 0,
            .layerCount = 1,
        },
        .imageOffset = {0, 0, 0},
        .imageExtent = {s->width, s->height, 1},
    };
    d->CmdCopyImageToBuffer(s->command_buffer, s->images[image_index],
                            VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                            s->buffer, 1, &copy);

    barrier.srcAccessMask = VK_ACCESS_TRANSFER_READ_BIT;
    barrier.dstAccessMask = VK_ACCESS_MEMORY_READ_BIT;
    barrier.oldLayout = VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL;
    barrier.newLayout = VK_IMAGE_LAYOUT_PRESENT_SRC_KHR;
    d->CmdPipelineBarrier(s->command_buffer,
                          VK_PIPELINE_STAGE_TRANSFER_BIT,
                          VK_PIPELINE_STAGE_ALL_COMMANDS_BIT, 0,
                          0, NULL, 0, NULL, 1, &barrier);

    result = d->EndCommandBuffer(s->command_buffer);
    if (result == VK_SUCCESS)
        result = d->ResetFences(d->handle, 1, &s->fence);
    if (result != VK_SUCCESS) {
        capture_runtime_failure(s, "command completion/fence reset", result);
        return;
    }

    /* The present wait semaphores belong exclusively to the real present.
     * vkDeviceWaitIdle in the present hook makes their rendering producers
     * complete, so this submission neither waits nor signals those semaphores. */
    VkSubmitInfo submit = {
        .sType = VK_STRUCTURE_TYPE_SUBMIT_INFO,
        .commandBufferCount = 1,
        .pCommandBuffers = &s->command_buffer,
    };
    result = d->QueueSubmit(queue, 1, &submit, s->fence);
    if (result == VK_SUCCESS)
        result = d->WaitForFences(d->handle, 1, &s->fence, VK_TRUE, UINT64_MAX);
    if (result != VK_SUCCESS) {
        capture_runtime_failure(s, "capture submission/fence wait", result);
        return;
    }
    s->present_layout_mask |= 1ULL << image_index;

    void *mapped = NULL;
    result = d->MapMemory(d->handle, s->memory, 0, VK_WHOLE_SIZE, 0, &mapped);
    if (result == VK_SUCCESS && s->memory_non_coherent) {
        VkMappedMemoryRange range = {
            .sType = VK_STRUCTURE_TYPE_MAPPED_MEMORY_RANGE,
            .memory = s->memory,
            .offset = 0,
            .size = VK_WHOLE_SIZE,
        };
        result = d->InvalidateMappedMemoryRanges(d->handle, 1, &range);
    }
    if (result == VK_SUCCESS && mapped != NULL) {
        bool swap_red_blue = s->format == VK_FORMAT_B8G8R8A8_UNORM ||
                             s->format == VK_FORMAT_B8G8R8A8_SRGB;
        recorder_submit_rgba(mapped, (int)s->width, (int)s->height,
                             (int)s->width * 4, false, swap_red_blue, timestamp_ns);
    } else {
        capture_runtime_failure(s, "memory map/invalidation",
                                result == VK_SUCCESS ? VK_ERROR_MEMORY_MAP_FAILED : result);
    }
    if (mapped != NULL) d->UnmapMemory(d->handle, s->memory);
}

static void record_present_layouts(const VkPresentInfoKHR *present, VkResult result) {
    if (present == NULL || present->pSwapchains == NULL ||
        present->pImageIndices == NULL) return;
    for (uint32_t i = 0; i < present->swapchainCount; ++i) {
        VkResult image_result = present->pResults != NULL ? present->pResults[i] : result;
        if (image_result < 0 || present->pImageIndices[i] >= 64) continue;
        recorder_vk_swapchain_t *swapchain = find_swapchain(present->pSwapchains[i]);
        if (swapchain != NULL) {
            swapchain->present_layout_mask |= 1ULL << present->pImageIndices[i];
        }
    }
}

static VkResult recorder_vk_QueuePresentKHR(
    VkQueue queue, const VkPresentInfoKHR *pPresentInfo) {
    recorder_vk_queue_t *queue_record = find_queue(queue);
    recorder_vk_swapchain_t *first_swapchain = NULL;
    if (pPresentInfo != NULL && pPresentInfo->swapchainCount > 0 &&
        pPresentInfo->pSwapchains != NULL) {
        first_swapchain = find_swapchain(pPresentInfo->pSwapchains[0]);
    }
    VkDevice device_handle = queue_record != NULL ? queue_record->device :
        (first_swapchain != NULL ? first_swapchain->device : VK_NULL_HANDLE);
    recorder_vk_device_t *device = device_handle != VK_NULL_HANDLE
        ? find_device(device_handle) : NULL;
    PFN_vkQueuePresentKHR real = device != NULL && device->QueuePresentKHR != NULL
        ? device->QueuePresentKHR : g_direct.QueuePresentKHR;
    if (real == NULL) return VK_ERROR_INITIALIZATION_FAILED;

    int64_t timestamp_ns = recorder_capture_timestamp();
    if (timestamp_ns == 0) {
        VkResult result = real(queue, pPresentInfo);
        record_present_layouts(pPresentInfo, result);
        return result;
    }

    if (queue_record != NULL && device != NULL && pPresentInfo != NULL &&
        pPresentInfo->pSwapchains != NULL && pPresentInfo->pImageIndices != NULL &&
        capture_functions_ready(device)) {
        /* Finishing all producers before the extra submission is intentional:
         * the application's binary wait semaphores remain signaled for, and are
         * consumed only by, the unmodified real vkQueuePresentKHR below. */
        VkResult idle_result = device->DeviceWaitIdle(device->handle);
        if (idle_result == VK_SUCCESS) {
            for (uint32_t i = 0; i < pPresentInfo->swapchainCount; ++i) {
                recorder_vk_swapchain_t *swapchain =
                    find_swapchain(pPresentInfo->pSwapchains[i]);
                if (swapchain != NULL && swapchain->device == device->handle) {
                    capture_image(swapchain, device, queue_record, queue,
                                  pPresentInfo->pImageIndices[i], timestamp_ns);
                }
            }
        } else if (first_swapchain != NULL) {
            capture_runtime_failure(first_swapchain, "vkDeviceWaitIdle", idle_result);
        }
    }

    /* Capture is strictly observational: even every failure above still reaches
     * the original queue and original VkPresentInfoKHR, including pResults. */
    VkResult result = real(queue, pPresentInfo);
    record_present_layouts(pPresentInfo, result);
    return result;
}
