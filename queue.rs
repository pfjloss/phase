#![cfg_attr(not(test), no_std)]

// SplitMix64 with rejection sampling to avoid modulo bias.
fn below(state: &mut u64, bound: u64) -> usize {
    let threshold = bound.wrapping_neg() % bound;
    loop {
        *state = state.wrapping_add(0x9e3779b97f4a7c15);
        let mut x = *state;
        x = (x ^ (x >> 30)).wrapping_mul(0xbf58476d1ce4e5b9);
        x = (x ^ (x >> 27)).wrapping_mul(0x94d049bb133111eb);
        x ^= x >> 31;
        if x >= threshold { return (x % bound) as usize; }
    }
}

// Pin the current song, then Fisher–Yates on the remaining positions.
fn shuffle(order: &mut [i32], current: usize, mut seed: u64) {
    if current >= order.len() { return; }
    for (i, slot) in order.iter_mut().enumerate() { *slot = i as i32; }
    order.swap(0, current);
    for i in (2..order.len()).rev() {
        let j = 1 + below(&mut seed, i as u64);
        // 1 <= j <= i < len, independent of the random seed.
        unsafe { core::ptr::swap(order.as_mut_ptr().add(i), order.as_mut_ptr().add(j)); }
    }
}

type Env = *const *const usize;
// JNI table offsets from jni.h. Borrow the Kotlin IntArray for one call.
#[no_mangle]
pub unsafe extern "system" fn Java_music_phase_Player_shuffle(
    env: Env, _: usize, array: usize, current: i32, seed: i64
) {
    let length: extern "system" fn(Env,usize)->i32 = core::mem::transmute(*(*env).add(171));
    let get: extern "system" fn(Env,usize,*mut u8)->*mut i32 = core::mem::transmute(*(*env).add(187));
    let release: extern "system" fn(Env,usize,*mut i32,i32) = core::mem::transmute(*(*env).add(195));
    let n = length(env,array);
    if current < 0 || current >= n { return; }
    let data = get(env,array,core::ptr::null_mut());
    if data.is_null() { return; }
    shuffle(core::slice::from_raw_parts_mut(data,n as usize),current as usize,seed as u64);
    release(env,array,data,0);
}
#[no_mangle]
pub extern "system" fn Java_music_phase_Player_move(_:usize,_:usize,n:i32,pos:i32,delta:i32,mode:i32,auto:i32)->i32 {
    if n<=0 {return -1}
    if auto!=0 && mode==2 {return pos}
    if auto!=0 && mode==0 && pos==n-1 {return -1}
    (pos.wrapping_add(delta)).rem_euclid(n)
}
#[test]
fn cycles(){
    for n in 1..100 {
        for seed in 0..100 {
            let mut list=vec![0;n];
            let current=seed as usize % n;
            shuffle(&mut list,current,seed);
            assert_eq!(list[0],current as i32);
            list.sort();
            assert!(list.into_iter().eq(0..n as i32));
        }
    }
    let mut permutations=std::collections::HashSet::new();
    for seed in 0..1000 {
        let mut a=[0;5];
        shuffle(&mut a,2,seed);
        permutations.insert(a);
    }
    assert_eq!(permutations.len(),24);
    let next=|p,d,m|Java_music_phase_Player_move(0,0,4,p,d,m,1);
    assert_eq!(next(3,1,0),-1);
    assert_eq!(next(3,1,1),0);
    assert_eq!(next(0,-1,1),3);
    assert_eq!(next(2,1,2),2);
}
