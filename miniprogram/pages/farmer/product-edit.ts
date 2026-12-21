import { requireFarmer } from '../../services/auth';
import { farmerApi, productImage } from '../../services/farmer';
import { categories } from '../../data/categories';

type ProductImageItem = { src: string; raw: string; local: boolean };

Page({
  data: {
    id:'', editing:false, categories, imageItems:[] as ProductImageItem[], originalCategory:'', storedProvenance:null as unknown,
    loading:false, saving:false, submitted:false,
    form:{ name:'', category:'蔬菜', origin:'', price:'', unit:'/ 500g', stock:'', description:'', badge:'' }
  },
  onLoad(options:{id?:string}) {
    if (!requireFarmer()) return;
    if (options.id) { this.setData({ id:options.id, editing:true, loading:true }); void this.load(options.id); }
  },
  async load(id:string) {
    try {
      let pageNo=0, product=null as import('../../services/farmer').FarmerProduct | null, total=0;
      do {
        const result=await farmerApi.products(pageNo,100);
        total=result.total;
        product=result.items.find(item=>item.id===id) || null;
        pageNo++;
      } while (!product && pageNo*100<total);
      if (!product) { wx.showToast({title:'商品不存在',icon:'none'}); wx.navigateBack(); return; }
      const values=product.images?.length ? product.images : product.image ? [product.image] : [];
      this.setData({
        originalCategory:product.category, storedProvenance:product.provenance || null,
        imageItems:values.map(raw=>({raw,src:productImage(raw),local:false})),
        form:{name:product.name,category:product.category,origin:product.origin,price:String(product.price),unit:product.unit,stock:String(product.stock),description:product.description,badge:product.badge || ''}
      });
    } catch(error) { wx.showModal({title:'加载失败',content:(error as Error).message || '请稍后重试',showCancel:false}); }
    finally { this.setData({loading:false}); }
  },
  onInput(event:InputEvent) { this.setData({ ['form.'+event.currentTarget.dataset.field]:event.detail.value }); },
  selectCategory(event:TapEvent) { this.setData({'form.category':event.currentTarget.dataset.category}); },
  chooseImages() {
    const remaining=8-(this.data.imageItems as ProductImageItem[]).length;
    if (remaining<=0) { wx.showToast({title:'最多上传8张商品图片',icon:'none'}); return; }
    wx.chooseMedia({count:remaining,mediaType:['image'],sourceType:['album','camera'],sizeType:['compressed'],success:result=>{
      const added=result.tempFiles.map(file=>file.tempFilePath).filter(Boolean).map(src=>({src,raw:'',local:true}));
      this.setData({imageItems:(this.data.imageItems as ProductImageItem[]).concat(added).slice(0,8)});
    },fail:result=>{if(!result.errMsg?.toLowerCase().includes('cancel')) wx.showToast({title:'无法打开图片选择器，请检查授权',icon:'none'});}});
  },
  removeImage(event:TapEvent) { const index=Number(event.currentTarget.dataset.index); this.setData({imageItems:(this.data.imageItems as ProductImageItem[]).filter((_,i)=>i!==index)}); },
  async saveProduct() {
    if (!requireFarmer() || this.data.loading || this.data.saving || this.data.submitted) return;
    const form=this.data.form;
    if(!form.name.trim() || !form.origin.trim() || !form.description.trim() || !form.unit.trim() || !form.category || !/^\d{1,6}(\.\d{1,2})?$/.test(form.price) || Number(form.price)<=0 || !/^\d{1,6}$/.test(form.stock)) { wx.showToast({title:'请完整填写商品信息',icon:'none'}); return; }
    if (!(this.data.imageItems as ProductImageItem[]).length) { wx.showToast({title:'请至少保留一张商品图片',icon:'none'}); return; }
    this.setData({saving:true});
    try {
      const images=this.data.imageItems as ProductImageItem[];
      for (let index=0; index<images.length; index++) {
        if (!images[index].local) continue;
        const uploaded=await farmerApi.uploadProductImage(images[index].src);
        images[index]={raw:uploaded.url,src:productImage(uploaded.url),local:false};
        this.setData({imageItems:[...images]});
      }
      const urls=images.map(item=>item.raw);
      const provenance=form.category===this.data.originalCategory ? this.data.storedProvenance : null;
      const body={name:form.name.trim(),category:form.category,origin:form.origin.trim(),description:form.description.trim(),price:Number(form.price).toFixed(2),unit:form.unit.trim(),badge:form.badge.trim(),image:urls[0],stock:Number(form.stock),images:urls,provenance};
      if (this.data.editing) await farmerApi.updateProduct(this.data.id,body); else await farmerApi.createProduct(body);
      wx.showToast({title:this.data.editing?'已保存并重新审核':'已提交审核',icon:'success'});
      this.setData({submitted:true});
      setTimeout(()=>wx.navigateBack({fail:()=>wx.redirectTo({url:'/pages/farmer/products'})}),450);
    } catch(error) { wx.showModal({title:'保存失败',content:(error as Error).message || '请稍后重试',showCancel:false}); }
    finally { this.setData({saving:false}); }
  }
});
