// Rear camera (id 0) of this phone is dead: answer it with the front camera (id 1).
// is_alias: x9 = address of std::string "device@3.6/internal/0"; returns w0 = 1 if it is camera 0 and the alias is on
    .text
is_alias:
    stp x29,x30,[sp,#-16]!
    mov x29,sp
    ldrb w10,[x9]
    cmp w10,#42              // 21 characters, stored inline
    b.ne 1f
    ldrb w10,[x9,#21]        // last character
    cmp w10,#'0'
    b.ne 1f
    ldrb w10,[x9,#20]
    cmp w10,#'/'
    b.ne 1f
    adrp x0,prop
    add x0,x0,:lo12:prop
    mov w1,wzr
    bl property_get_bool
    and w0,w0,#0xff
    cmp w0,#0
    cset w0,eq
    b 2f
1:  mov w0,wzr
2:  ldp x29,x30,[sp],#16
    ret

// replaces "bl HidlProviderInfo::startDeviceInterface(name)": x0=this x1=&name x8=result
    .globl hook_start
hook_start:
    sub sp,sp,#80
    stp x29,x30,[sp,#64]
    add x29,sp,#64
    stp x0,x1,[sp]
    str x8,[sp,#16]
    mov x9,x1
    bl is_alias
    mov w10,w0
    ldp x0,x1,[sp]
    ldr x8,[sp,#16]
    cbz w10,1f
    ldp x9,x10,[x1]
    ldr x11,[x1,#16]
    stp x9,x10,[sp,#32]
    str x11,[sp,#48]
    mov w9,#'1'
    strb w9,[sp,#53]         // 32+21
    add x1,sp,#32
1:  bl startDeviceInterface
    ldp x29,x30,[sp,#64]
    add sp,sp,#80
    ret

// the same inside HidlDeviceInfo3::startDeviceInterface(); the flashlight keeps the real unit
    .globl hook_dev
hook_dev:
    ldr x9,[x29,#8]          // who called startDeviceInterface()
    adrp x10,torch_ret
    add x10,x10,:lo12:torch_ret
    cmp x9,x10
    b.ne hook_start
    b startDeviceInterface

// getSystemCameraKind(): x0 = DeviceInfo3; camera 0 says "facing back", everything is public
    .globl hook_kind
hook_kind:
    sub sp,sp,#80
    stp x29,x30,[sp,#64]
    add x29,sp,#64
    str x19,[sp,#48]
    mov x19,x0
    add x9,x0,#8
    bl is_alias
    cbz w0,1f
    add x8,sp,#8
    add x0,x19,#0x130
    mov w1,#5
    movk w1,#8,lsl #16       // android.lens.facing
    bl find
    ldr x8,[sp,#24]          // count
    cbz x8,1f
    ldr x9,[sp,#32]          // data
    mov w10,#1               // BACK
    strb w10,[x9]
1:  mov w0,wzr
    ldr x19,[sp,#48]
    ldp x29,x30,[sp,#64]
    add sp,sp,#80
    ret

// Camera3Device::createCaptureRequest(): replaces "bl find(REQUEST_INPUT_STREAMS)"; x0 = request settings, x27 = Camera3Device
// Apps turn photos for a camera that faces away; this one faces the user: sideways (0 <-> 180) is the other way round.
    .globl hook_req
hook_req:
    sub sp,sp,#96
    stp x29,x30,[sp,#80]
    add x29,sp,#80
    stp x0,x1,[sp]
    str x8,[sp,#16]
    add x9,x27,#0xe8
    ldrb w10,[x9]
    cmp w10,#2               // id is one character: "0"
    b.ne 1f
    ldrb w10,[x9,#1]
    cmp w10,#'0'
    b.ne 1f
    adrp x0,prop
    add x0,x0,:lo12:prop
    mov w1,wzr
    bl property_get_bool
    tst w0,#0xff
    b.ne 1f
    add x8,sp,#24
    ldr x0,[sp]
    mov w1,#3
    movk w1,#7,lsl #16       // android.jpeg.orientation
    bl find
    ldr x8,[sp,#40]          // count
    cbz x8,1f
    ldr x9,[sp,#48]          // data
    ldr w10,[x9]
    cbz w10,2f
    cmp w10,#180
    b.ne 1f
    str wzr,[x9]
    b 1f
2:  mov w10,#180
    str w10,[x9]
1:  ldp x0,x1,[sp]
    ldr x8,[sp,#16]
    ldp x29,x30,[sp,#80]
    add sp,sp,#96
    b find

// HidlDeviceInfo3::startDeviceInterface(): replaces "ldr x21,[x19,#0x1a8]" (the connection saved at start).
// The flashlight must not get the saved one (that is the front camera), so it connects afresh through hook_dev.
    .globl hook_saved
hook_saved:
    ldr x21,[x19,#0x1a8]
    ldr x9,[x29,#8]
    adrp x10,torch_ret
    add x10,x10,:lo12:torch_ret
    cmp x9,x10
    csel x21,xzr,x21,eq
    ret
