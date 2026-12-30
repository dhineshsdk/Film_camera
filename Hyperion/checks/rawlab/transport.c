// Diagnostic transfer only. Never share queue handles with the pinned Film renderer.
// An Image.Plane is mapped foreign memory. Only import complete aligned pages.
// Compare every byte following a real queue submission before reporting success.
#include <jni.h>
#include <vulkan/vulkan_core.h>
#include <stdint.h>
extern void *memcpy(void *,const void *,size_t);

static uint32_t coherent(VkPhysicalDevice gpu, uint32_t mask) {
    VkPhysicalDeviceMemoryProperties props;
    vkGetPhysicalDeviceMemoryProperties(gpu,&props);
    uint32_t flags=VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT|VK_MEMORY_PROPERTY_HOST_COHERENT_BIT;
    for(uint32_t i=0;i<props.memoryTypeCount;i++)
        if((mask&(1u<<i)) && (props.memoryTypes[i].propertyFlags&flags)==flags)return i;
    return UINT32_MAX;
}

#define VK(call) do { VkResult r=(call); if(r!=VK_SUCCESS){result[1]=r;goto done;} } while(0)
JNIEXPORT void JNICALL Java_studio_lab_Bracket_probe(JNIEnv* env,jclass cls,jobject data,jintArray report) {
    jint result[11]={0};
    VkInstance instance=0;
    VkPhysicalDevice gpu=0;
    VkDevice device=0;
    VkBuffer src=0,dst=0;
    VkDeviceMemory in=0,out=0;
    VkCommandPool pool=0;
    void* mapped=0;
    uint8_t* host=(*env)->GetDirectBufferAddress(env,data);
    jlong length=(*env)->GetDirectBufferCapacity(env,data);
    if(!host||length<=0||length>134217728||length%4)goto done;
    result[0]=1;
    VkApplicationInfo app={.sType=VK_STRUCTURE_TYPE_APPLICATION_INFO,.apiVersion=VK_API_VERSION_1_1};
    VkInstanceCreateInfo ci={.sType=VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO,.pApplicationInfo=&app};
    VK(vkCreateInstance(&ci,0,&instance));
    uint32_t n=1;
    VkResult enumerate=vkEnumeratePhysicalDevices(instance,&n,&gpu);
    if(enumerate!=VK_SUCCESS && enumerate!=VK_INCOMPLETE){result[1]=enumerate;goto done;}
    if(!gpu)goto done;
    result[0]=2;
    VkPhysicalDeviceExternalMemoryHostPropertiesEXT hp={.sType=VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_EXTERNAL_MEMORY_HOST_PROPERTIES_EXT};
    VkPhysicalDeviceProperties2 properties={.sType=VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_PROPERTIES_2,.pNext=&hp};
    vkGetPhysicalDeviceProperties2(gpu,&properties);
    VkDeviceSize align=hp.minImportedHostPointerAlignment;
    result[2]=align;
    int hasAlignment=align!=0;
    if(!align)align=1;
    result[3]=(uintptr_t)host%align;
    VkDeviceSize bytes=length-length%align;
    result[4]=bytes;result[5]=length-bytes;
    const VkExternalMemoryHandleTypeFlagBits type=VK_EXTERNAL_MEMORY_HANDLE_TYPE_HOST_MAPPED_FOREIGN_MEMORY_BIT_EXT;
    VkPhysicalDeviceExternalBufferInfo ext={.sType=VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_EXTERNAL_BUFFER_INFO,
        .usage=VK_BUFFER_USAGE_TRANSFER_SRC_BIT,.handleType=type};
    VkExternalBufferProperties bp={.sType=VK_STRUCTURE_TYPE_EXTERNAL_BUFFER_PROPERTIES};
    vkGetPhysicalDeviceExternalBufferProperties(gpu,&ext,&bp);
    result[6]=bp.externalMemoryProperties.externalMemoryFeatures;
    // Query buffer support separately. A reported import capability does not
    // mean that the vendor RAW image layout can be bound as a storage buffer.
    ext.handleType=VK_EXTERNAL_MEMORY_HANDLE_TYPE_DMA_BUF_BIT_EXT;
    vkGetPhysicalDeviceExternalBufferProperties(gpu,&ext,&bp);
    result[9]=bp.externalMemoryProperties.externalMemoryFeatures;
    ext.usage=VK_BUFFER_USAGE_STORAGE_BUFFER_BIT;
    vkGetPhysicalDeviceExternalBufferProperties(gpu,&ext,&bp);
    result[10]=bp.externalMemoryProperties.externalMemoryFeatures;
    // A RAW_SENSOR image is not a BLOB. Do not bind an opaque AHB as a buffer.
    // If host import is unavailable, verify the full staging upload instead.
    int direct=hasAlignment && (result[6]&VK_EXTERNAL_MEMORY_FEATURE_IMPORTABLE_BIT) &&
               !result[3] && bytes && length-bytes<=65536 && !(bytes%4);
#ifdef _WIN32
    // Desktop replay uses a Java-owned direct buffer, never foreign camera memory.
    direct=0;
#endif
    if(!direct)bytes=length;
    result[0]=3;
    VkQueueFamilyProperties families[32];
    n=32;vkGetPhysicalDeviceQueueFamilyProperties(gpu,&n,families);
    uint32_t q=0;
    while(q<n && !(families[q].queueFlags&VK_QUEUE_GRAPHICS_BIT))q++;
    if(q==n)goto done;
    float priority=0.5f;
    VkDeviceQueueCreateInfo queueInfo={.sType=VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO,.queueFamilyIndex=q,.queueCount=1,.pQueuePriorities=&priority};
    const char* extension=VK_EXT_EXTERNAL_MEMORY_HOST_EXTENSION_NAME;
    VkDeviceCreateInfo dc={.sType=VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO,.queueCreateInfoCount=1,.pQueueCreateInfos=&queueInfo,
        .enabledExtensionCount=direct?1:0,.ppEnabledExtensionNames=&extension};
    VK(vkCreateDevice(gpu,&dc,0,&device));
    VkQueue queue;
    vkGetDeviceQueue(device,q,0,&queue);
    PFN_vkGetMemoryHostPointerPropertiesEXT get=(PFN_vkGetMemoryHostPointerPropertiesEXT)vkGetDeviceProcAddr(device,"vkGetMemoryHostPointerPropertiesEXT");
    if(direct && !get)goto done;
    result[0]=4;
    VkMemoryHostPointerPropertiesEXT hostProps={.sType=VK_STRUCTURE_TYPE_MEMORY_HOST_POINTER_PROPERTIES_EXT};
    if(direct){VK(get(device,type,host,&hostProps));}
    result[7]=hostProps.memoryTypeBits;
    VkExternalMemoryBufferCreateInfo eb={.sType=VK_STRUCTURE_TYPE_EXTERNAL_MEMORY_BUFFER_CREATE_INFO,.handleTypes=type};
    VkBufferCreateInfo bc={.sType=VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO,.size=bytes,.usage=VK_BUFFER_USAGE_TRANSFER_SRC_BIT,.pNext=direct?&eb:0};
    VK(vkCreateBuffer(device,&bc,0,&src));
    VkMemoryRequirements req;
    vkGetBufferMemoryRequirements(device,src,&req);
    uint32_t mem=coherent(gpu,req.memoryTypeBits&(direct?hostProps.memoryTypeBits:UINT32_MAX));
    if(mem==UINT32_MAX || (direct && req.size>bytes))goto done;
    result[0]=5;
    VkMemoryDedicatedAllocateInfo ded={.sType=VK_STRUCTURE_TYPE_MEMORY_DEDICATED_ALLOCATE_INFO,.buffer=src};
    VkImportMemoryHostPointerInfoEXT imp={.sType=VK_STRUCTURE_TYPE_IMPORT_MEMORY_HOST_POINTER_INFO_EXT,
        .pNext=&ded,.handleType=type,.pHostPointer=host};
    VkMemoryAllocateInfo alloc={.sType=VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO,.allocationSize=direct?bytes:req.size,.memoryTypeIndex=mem,.pNext=direct?&imp:0};
    VK(vkAllocateMemory(device,&alloc,0,&in));
    VK(vkBindBufferMemory(device,src,in,0));
    if(!direct){
        void* staging=0;
        VK(vkMapMemory(device,in,0,length,0,&staging));
        memcpy(staging,host,(size_t)length);
        vkUnmapMemory(device,in);
    }
    result[0]=6;
    bc.pNext=0;bc.size=length;bc.usage=VK_BUFFER_USAGE_TRANSFER_DST_BIT;
    VK(vkCreateBuffer(device,&bc,0,&dst));
    vkGetBufferMemoryRequirements(device,dst,&req);
    alloc.pNext=0;alloc.allocationSize=req.size;alloc.memoryTypeIndex=coherent(gpu,req.memoryTypeBits);
    if(alloc.memoryTypeIndex==UINT32_MAX)goto done;
    VK(vkAllocateMemory(device,&alloc,0,&out));
    VK(vkBindBufferMemory(device,dst,out,0));
    VkCommandPoolCreateInfo pc={.sType=VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO,.queueFamilyIndex=q};
    VK(vkCreateCommandPool(device,&pc,0,&pool));
    VkCommandBufferAllocateInfo ca={.sType=VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO,.commandPool=pool,.commandBufferCount=1};
    VkCommandBuffer cmd;
    VK(vkAllocateCommandBuffers(device,&ca,&cmd));
    VkCommandBufferBeginInfo begin={.sType=VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO};
    VK(vkBeginCommandBuffer(cmd,&begin));
    VkBufferCopy copy={.size=bytes};
    vkCmdCopyBuffer(cmd,src,dst,1,&copy);
    if(length>bytes)vkCmdUpdateBuffer(cmd,dst,bytes,length-bytes,host+bytes);
    VkMemoryBarrier barrier={.sType=VK_STRUCTURE_TYPE_MEMORY_BARRIER,.srcAccessMask=VK_ACCESS_TRANSFER_WRITE_BIT,.dstAccessMask=VK_ACCESS_HOST_READ_BIT};
    vkCmdPipelineBarrier(cmd,VK_PIPELINE_STAGE_TRANSFER_BIT,VK_PIPELINE_STAGE_HOST_BIT,0,1,&barrier,0,0,0,0);
    VK(vkEndCommandBuffer(cmd));
    result[0]=7;
    VkSubmitInfo submit={.sType=VK_STRUCTURE_TYPE_SUBMIT_INFO,.commandBufferCount=1,.pCommandBuffers=&cmd};
    VK(vkQueueSubmit(queue,1,&submit,0));
    VK(vkQueueWaitIdle(queue));
    VK(vkMapMemory(device,out,0,length,0,&mapped));
    result[0]=8;
    for(jlong i=0;i<length;i++)if(host[i]!=((uint8_t*)mapped)[i])result[8]++;
    if(!result[8])result[0]=direct?9:10;
done:
    if(mapped)vkUnmapMemory(device,out);
    if(pool)vkDestroyCommandPool(device,pool,0);
    if(dst)vkDestroyBuffer(device,dst,0);
    if(src)vkDestroyBuffer(device,src,0);
    if(out)vkFreeMemory(device,out,0);
    if(in)vkFreeMemory(device,in,0);
    if(device)vkDestroyDevice(device,0);
    if(instance)vkDestroyInstance(instance,0);
    (*env)->SetIntArrayRegion(env,report,0,11,result);
}
